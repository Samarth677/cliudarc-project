package com.cloudarc.core.service;

import com.cloudarc.core.error.ValidationException;
import com.cloudarc.core.model.DocumentStatus;
import com.cloudarc.core.model.DocumentSummary;
import com.cloudarc.core.model.DocumentType;
import com.cloudarc.core.port.DocumentRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Table and dashboard reads. Both work over the newest {@link #WINDOW} summaries, which come from an index query
 * and not a scan. Search and non-date sorting happen in memory because DynamoDB can do neither from one index;
 * {@code truncated} tells the client when older documents were left out.
 */
public final class QueryService {
    static final int WINDOW = 2000;
    private static final int MAX_PAGE_SIZE = 100;

    private static final Map<String, Comparator<DocumentSummary>> SORTS = Map.of(
            "createdAt", Comparator.comparing(DocumentSummary::createdAt),
            "filename", Comparator.comparing(d -> d.filename().toLowerCase(Locale.ROOT)),
            "type", Comparator.comparing(DocumentSummary::type),
            "status", Comparator.comparing(DocumentSummary::status),
            "processingMillis", nullsLow(DocumentSummary::processingMillis),
            "confidence", nullsLow(DocumentSummary::confidence));

    private final DocumentRepository repository;
    private final Clock clock;

    public QueryService(DocumentRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public record Query(String search, DocumentStatus status, DocumentType type, String sort, boolean ascending,
                        int page, int pageSize) {
    }

    public record Page(List<DocumentSummary> items, int page, int pageSize, int total, boolean truncated) {
    }

    public record Day(String date, int completed, int failed) {
    }

    public record Stats(int total, int completed, int pending, int failed, Long averageProcessingMillis,
                        Double averageConfidence, int demoCount, int needsReview, Map<DocumentType, Integer> byType,
                        List<Day> trend, List<DocumentSummary> recent, boolean truncated) {
    }

    public Page search(Query q) {
        Comparator<DocumentSummary> order = SORTS.get(q.sort());
        if (order == null) {
            throw new ValidationException("sort", "must be one of " + new java.util.TreeSet<>(SORTS.keySet()));
        }
        if (q.page() < 1 || q.pageSize() < 1 || q.pageSize() > MAX_PAGE_SIZE) {
            throw new ValidationException("page", "and pageSize must be positive, with pageSize at most 100");
        }
        List<DocumentSummary> window = repository.listNewest(q.status(), WINDOW);
        String needle = q.search() == null ? "" : q.search().trim().toLowerCase(Locale.ROOT);
        List<DocumentSummary> hits = window.stream()
                .filter(d -> q.type() == null || d.type() == q.type())
                .filter(d -> needle.isEmpty() || d.filename().toLowerCase(Locale.ROOT).contains(needle)
                        || d.vendorName() != null && d.vendorName().toLowerCase(Locale.ROOT).contains(needle))
                .sorted((q.ascending() ? order : order.reversed()).thenComparing(DocumentSummary::id))
                .toList();
        int from = (int) Math.min(hits.size(), (q.page() - 1L) * q.pageSize());
        int to = Math.min(hits.size(), from + q.pageSize());
        return new Page(hits.subList(from, to), q.page(), q.pageSize(), hits.size(), window.size() == WINDOW);
    }

    public Stats stats(int days) {
        if (days < 1 || days > 90) {
            throw new ValidationException("days", "must be between 1 and 90");
        }
        List<DocumentSummary> all = repository.listNewest(null, WINDOW);
        LocalDate today = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        Map<LocalDate, int[]> perDay = new LinkedHashMap<>();
        for (int i = days - 1; i >= 0; i--) {
            perDay.put(today.minusDays(i), new int[2]);
        }
        Map<DocumentType, Integer> byType = new EnumMap<>(DocumentType.class);
        int completed = 0;
        int failed = 0;
        for (DocumentSummary d : all) {
            byType.merge(d.type(), 1, Integer::sum);
            boolean ok = d.status() == DocumentStatus.COMPLETED;
            completed += ok ? 1 : 0;
            failed += d.status() == DocumentStatus.FAILED ? 1 : 0;
            int[] day = perDay.get(LocalDate.ofInstant(d.createdAt(), ZoneOffset.UTC));
            if (day != null && d.status().isTerminal()) {
                day[ok ? 0 : 1]++;
            }
        }
        List<DocumentSummary> done = all.stream().filter(d -> d.status() == DocumentStatus.COMPLETED).toList();
        List<Day> trend = new ArrayList<>();
        perDay.forEach((date, n) -> trend.add(new Day(date.toString(), n[0], n[1])));
        Double avgMillis = average(done, d -> d.processingMillis() == null ? null : d.processingMillis().doubleValue());
        return new Stats(all.size(), completed, all.size() - completed - failed, failed,
                avgMillis == null ? null : Math.round(avgMillis), average(done, DocumentSummary::confidence),
                (int) all.stream().filter(DocumentSummary::demo).count(),
                (int) done.stream().filter(d -> d.warningCount() > 0).count(), byType, trend,
                all.stream().sorted(Comparator.comparing(DocumentSummary::updatedAt).reversed()).limit(8).toList(),
                all.size() == WINDOW);
    }

    private static Double average(List<DocumentSummary> in, Function<DocumentSummary, Double> value) {
        double[] v = in.stream().map(value).filter(Objects::nonNull).mapToDouble(Double::doubleValue).toArray();
        return v.length == 0 ? null : java.util.Arrays.stream(v).average().getAsDouble();
    }

    private static <T extends Comparable<T>> Comparator<DocumentSummary> nullsLow(Function<DocumentSummary, T> key) {
        return Comparator.comparing(key, Comparator.nullsFirst(Comparator.naturalOrder()));
    }
}

package com.cloudarc.core.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The persisted state of one document. Instances are immutable; {@link #with} returns a changed copy.
 * {@code version} backs optimistic locking and is incremented by the repository on each write.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public final class DocumentRecord {
    @JsonProperty private String id;
    @JsonProperty private DocumentType type;
    @JsonProperty private String filename;
    @JsonProperty private long sizeBytes;
    @JsonProperty private Integer pageCount;
    @JsonProperty private DocumentStatus status;
    @JsonProperty private Map<FieldName, FieldValue> fields = Map.of();
    @JsonProperty private List<LineItem> lineItems = List.of();
    @JsonProperty private List<KeyValue> keyValues = List.of();
    @JsonProperty private List<ReviewWarning> warnings = List.of();
    @JsonProperty private Double confidence;
    @JsonProperty private Extraction.ConfidenceMethod confidenceMethod;
    @JsonProperty private String engine;
    @JsonProperty private ProcessingError error;
    @JsonProperty private List<TimelineEvent> timeline = List.of();
    @JsonProperty private int attempt = 1;
    @JsonProperty private long version;
    @JsonProperty private boolean demo;
    @JsonProperty private boolean edited;
    @JsonProperty private String objectKey;
    @JsonProperty private String textKey;
    @JsonProperty private Instant createdAt;
    @JsonProperty private Instant updatedAt;
    @JsonProperty private Instant startedAt;
    @JsonProperty private Instant finishedAt;

    private DocumentRecord() {
    }

    public static DocumentRecord create(String id, DocumentType type, String filename, long sizeBytes,
                                        String objectKey, boolean demo, Instant now) {
        DocumentRecord r = new DocumentRecord();
        r.id = id;
        r.type = type;
        r.filename = filename;
        r.sizeBytes = sizeBytes;
        r.objectKey = objectKey;
        r.demo = demo;
        r.status = DocumentStatus.PENDING_UPLOAD;
        r.createdAt = now;
        r.updatedAt = now;
        r.timeline = List.of(new TimelineEvent(DocumentStatus.PENDING_UPLOAD, now, 1, null));
        return r;
    }

    /** Applies a change to a copy of this record. */
    public DocumentRecord with(Consumer<Editor> change) {
        DocumentRecord c = new DocumentRecord();
        c.id = id;
        c.type = type;
        c.filename = filename;
        c.sizeBytes = sizeBytes;
        c.pageCount = pageCount;
        c.status = status;
        c.fields = fields;
        c.lineItems = lineItems;
        c.keyValues = keyValues;
        c.warnings = warnings;
        c.confidence = confidence;
        c.confidenceMethod = confidenceMethod;
        c.engine = engine;
        c.error = error;
        c.timeline = timeline;
        c.attempt = attempt;
        c.version = version;
        c.demo = demo;
        c.edited = edited;
        c.objectKey = objectKey;
        c.textKey = textKey;
        c.createdAt = createdAt;
        c.updatedAt = updatedAt;
        c.startedAt = startedAt;
        c.finishedAt = finishedAt;
        change.accept(c.new Editor());
        return c;
    }

    /** Mutators available only inside {@link #with}. */
    public final class Editor {
        private Editor() {
        }

        /** Moves to a new status and appends to the timeline. Illegal moves throw. */
        public Editor moveTo(DocumentStatus target, Instant now, String note) {
            if (!status.canTransitionTo(target)) {
                throw new IllegalStateException("Illegal transition " + status + " -> " + target);
            }
            status = target;
            updatedAt = now;
            List<TimelineEvent> events = new ArrayList<>(timeline);
            events.add(new TimelineEvent(target, now, attempt, note));
            timeline = List.copyOf(events);
            return this;
        }

        public Editor type(DocumentType value) {
            type = value;
            return this;
        }

        public Editor sizeBytes(long value) {
            sizeBytes = value;
            return this;
        }

        public Editor version(long value) {
            version = value;
            return this;
        }

        public Editor updatedAt(Instant value) {
            updatedAt = value;
            return this;
        }

        public Editor startedAt(Instant value) {
            startedAt = value;
            finishedAt = null;
            return this;
        }

        public Editor finishedAt(Instant value) {
            finishedAt = value;
            return this;
        }

        public Editor error(ProcessingError value) {
            error = value;
            return this;
        }

        public Editor nextAttempt() {
            attempt++;
            error = null;
            startedAt = null;
            finishedAt = null;
            return this;
        }

        public Editor textKey(String value) {
            textKey = value;
            return this;
        }

        public Editor extraction(Extraction x) {
            engine = x.engine();
            confidenceMethod = x.confidenceMethod();
            pageCount = x.pageCount();
            fields = copy(x.fields());
            lineItems = x.lineItems();
            keyValues = x.keyValues();
            confidence = averageConfidence(x);
            return this;
        }

        public Editor fields(Map<FieldName, FieldValue> value) {
            fields = copy(value);
            return this;
        }

        public Editor lineItems(List<LineItem> value) {
            lineItems = List.copyOf(value);
            return this;
        }

        public Editor warnings(List<ReviewWarning> value) {
            warnings = List.copyOf(value);
            return this;
        }

        public Editor edited() {
            edited = true;
            return this;
        }
    }

    private static Map<FieldName, FieldValue> copy(Map<FieldName, FieldValue> in) {
        return in.isEmpty() ? Map.of() : java.util.Collections.unmodifiableMap(new EnumMap<>(in));
    }

    /** Mean over the values that were found. Missing fields surface as warnings, not as a lower score. */
    private static Double averageConfidence(Extraction x) {
        List<Double> scores = new ArrayList<>();
        x.fields().values().forEach(f -> scores.add(f.confidence()));
        x.keyValues().forEach(k -> scores.add(k.confidence()));
        return scores.stream().filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).average()
                .stream().boxed().map(d -> Math.round(d * 1000) / 1000.0).findFirst().orElse(null);
    }

    /** Wall-clock time from the start of processing to the end, or null while it is still running. */
    public Long processingMillis() {
        return startedAt == null || finishedAt == null ? null : Duration.between(startedAt, finishedAt).toMillis();
    }

    public String id() { return id; }
    public DocumentType type() { return type; }
    public String filename() { return filename; }
    public long sizeBytes() { return sizeBytes; }
    public Integer pageCount() { return pageCount; }
    public DocumentStatus status() { return status; }
    public Map<FieldName, FieldValue> fields() { return fields; }
    public List<LineItem> lineItems() { return lineItems; }
    public List<KeyValue> keyValues() { return keyValues; }
    public List<ReviewWarning> warnings() { return warnings; }
    public Double confidence() { return confidence; }
    public Extraction.ConfidenceMethod confidenceMethod() { return confidenceMethod; }
    public String engine() { return engine; }
    public ProcessingError error() { return error; }
    public List<TimelineEvent> timeline() { return timeline; }
    public int attempt() { return attempt; }
    public long version() { return version; }
    public boolean demo() { return demo; }
    public boolean edited() { return edited; }
    public String objectKey() { return objectKey; }
    public String textKey() { return textKey; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
    public Instant startedAt() { return startedAt; }
    public Instant finishedAt() { return finishedAt; }
}

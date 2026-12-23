package com.cloudarc.core.model;

/** One row of an invoice table. Any part the document does not show is null. */
public record LineItem(String description, String quantity, String unitPrice, String amount, Double confidence) {
}

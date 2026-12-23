package com.cloudarc.core.model;

/** A label and value pair found on a financial document that has no fixed field schema. */
public record KeyValue(String key, String value, Double confidence) {
}

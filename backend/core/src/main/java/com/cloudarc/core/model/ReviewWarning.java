package com.cloudarc.core.model;

/** Something a reviewer should look at. A warning never changes an extracted value. */
public record ReviewWarning(String code, FieldName field, String message) {
}

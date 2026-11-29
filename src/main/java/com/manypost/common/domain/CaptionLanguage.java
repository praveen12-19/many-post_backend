package com.manypost.common.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum CaptionLanguage {
    EN("en"),
    TA("ta"),
    EN_TA("en-ta");

    private final String value;

    CaptionLanguage(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static CaptionLanguage fromValue(String raw) {
        if (raw == null) {
            return null;
        }
        for (CaptionLanguage lang : values()) {
            if (lang.value.equalsIgnoreCase(raw.trim())) {
                return lang;
            }
        }
        throw new IllegalArgumentException("Unsupported caption language: " + raw);
    }
}

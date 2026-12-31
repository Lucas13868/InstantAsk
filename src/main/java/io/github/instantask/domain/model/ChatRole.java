package io.github.instantask.domain.model;

public enum ChatRole {
    USER("user"),
    ASSISTANT("assistant");

    private final String apiValue;

    ChatRole(String apiValue) {
        this.apiValue = apiValue;
    }

    public String apiValue() {
        return apiValue;
    }
}

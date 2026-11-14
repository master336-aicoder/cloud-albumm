package com.cloudalbum.library.domain;

public enum SizeCode {
    S(320), M(800), L(1600);

    private final int maxEdge;

    SizeCode(int maxEdge) {
        this.maxEdge = maxEdge;
    }

    public int maxEdge() {
        return maxEdge;
    }

    public static SizeCode parse(String value) {
        if (value == null) {
            return S;
        }
        return switch (value.toLowerCase()) {
            case "s" -> S;
            case "m" -> M;
            case "l" -> L;
            default -> throw new IllegalArgumentException("invalid size: " + value);
        };
    }
}
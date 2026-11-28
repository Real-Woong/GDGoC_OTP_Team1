package com.gdgoc.otp.rule.rules;

import java.util.Map;
import java.util.Optional;

/**
 * 중첩 JSON 규칙 수치(Map)에서 값을 꺼내는 도우미. 값이 없거나 타입이 다르면 빈 Optional.
 */
final class Params {

    private Params() {
    }

    static Optional<Number> number(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Number number ? Optional.of(number) : Optional.empty();
    }

    static Optional<String> string(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String text && !text.isBlank() ? Optional.of(text) : Optional.empty();
    }

    @SuppressWarnings("unchecked")
    static Optional<Map<String, Object>> object(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value instanceof Map<?, ?> nested ? Optional.of((Map<String, Object>) nested) : Optional.empty();
    }
}

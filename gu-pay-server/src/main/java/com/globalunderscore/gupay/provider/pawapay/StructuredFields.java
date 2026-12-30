package com.globalunderscore.gupay.provider.pawapay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal RFC 8941 dictionary parser for the HTTP message signature headers (RFC 9421):
 * {@code Signature-Input: sig-pp=("@method" "@path");alg="ecdsa-p256-sha256";keyid="K";created=1;expires=2}
 * {@code Signature: sig-pp=:BASE64:} and {@code Content-Digest: sha-512=:BASE64:}.
 * Only what those headers use is supported: inner lists of strings, byte sequences, tokens, integers, strings, params.
 */
final class StructuredFields {

    /** One dictionary member. {@code rawValue}: the member text after "label=", exactly as received. */
    record Member(String label, String rawValue, List<String> innerList, String bytes, Map<String, String> params) {
    }

    private StructuredFields() {
    }

    static Map<String, Member> parseDictionary(String header) {
        Map<String, Member> out = new LinkedHashMap<>();
        if (header == null) {
            return out;
        }
        for (String part : splitTopLevel(header)) {
            String member = part.strip();
            if (member.isEmpty()) {
                continue;
            }
            int eq = member.indexOf('=');
            if (eq <= 0) {
                throw new IllegalArgumentException("dictionary member without value");
            }
            String label = member.substring(0, eq).strip();
            String raw = member.substring(eq + 1).strip();
            out.put(label, parseMember(label, raw));
        }
        return out;
    }

    private static Member parseMember(String label, String raw) {
        List<String> inner = null;
        String bytes = null;
        int pos;
        if (raw.startsWith("(")) {
            int close = findInnerListEnd(raw);
            inner = parseInnerList(raw.substring(1, close));
            pos = close + 1;
        } else if (raw.startsWith(":")) {
            int close = raw.indexOf(':', 1);
            if (close < 0) {
                throw new IllegalArgumentException("unterminated byte sequence");
            }
            bytes = raw.substring(1, close);
            pos = close + 1;
        } else {
            int semi = raw.indexOf(';');
            pos = semi < 0 ? raw.length() : semi;
        }
        return new Member(label, raw, inner, bytes, parseParams(raw.substring(pos)));
    }

    private static int findInnerListEnd(String raw) {
        boolean quoted = false;
        for (int i = 1; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quoted && c == '\\') {
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (c == ')' && !quoted) {
                return i;
            }
        }
        throw new IllegalArgumentException("unterminated inner list");
    }

    private static List<String> parseInnerList(String body) {
        List<String> items = new ArrayList<>();
        int i = 0;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == ' ') {
                i++;
            } else if (c == '"') {
                StringBuilder value = new StringBuilder();
                i++;
                while (i < body.length() && body.charAt(i) != '"') {
                    if (body.charAt(i) == '\\' && i + 1 < body.length()) {
                        i++;
                    }
                    value.append(body.charAt(i++));
                }
                i++;
                items.add(value.toString());
                while (i < body.length() && body.charAt(i) != ' ') {
                    i++;                                  // component parameters (;sf, ;key=...) are not used here
                }
            } else {
                throw new IllegalArgumentException("inner list items must be strings");
            }
        }
        return items;
    }

    private static Map<String, String> parseParams(String text) {
        Map<String, String> params = new LinkedHashMap<>();
        for (String p : splitOutsideQuotes(text, ';')) {
            String param = p.strip();
            if (param.isEmpty()) {
                continue;
            }
            int eq = param.indexOf('=');
            String key = eq < 0 ? param : param.substring(0, eq).strip();
            String value = eq < 0 ? "?1" : param.substring(eq + 1).strip();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1).replace("\\\"", "\"").replace("\\\\", "\\");
            }
            params.put(key, value);
        }
        return params;
    }

    private static List<String> splitTopLevel(String header) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        boolean bytes = false;
        int start = 0;
        for (int i = 0; i < header.length(); i++) {
            char c = header.charAt(i);
            if (quoted) {
                if (c == '\\') {
                    i++;
                } else if (c == '"') {
                    quoted = false;
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ':' && depth == 0) {
                bytes = !bytes;
            } else if (!bytes && c == '(') {
                depth++;
            } else if (!bytes && c == ')') {
                depth--;
            } else if (c == ',' && depth == 0 && !bytes) {
                parts.add(header.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(header.substring(start));
        return parts;
    }

    private static List<String> splitOutsideQuotes(String text, char separator) {
        List<String> parts = new ArrayList<>();
        boolean quoted = false;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted && c == '\\') {
                i++;
            } else if (c == '"') {
                quoted = !quoted;
            } else if (c == separator && !quoted) {
                parts.add(text.substring(start, i));
                start = i + 1;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }
}

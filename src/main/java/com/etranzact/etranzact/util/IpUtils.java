package com.etranzact.etranzact.util;

import jakarta.servlet.http.HttpServletRequest;

import java.util.regex.Pattern;

public final class IpUtils {

    // Matches private/loopback ranges — only trust X-Forwarded-For when the direct peer is one of these
    private static final Pattern PRIVATE_IP = Pattern.compile(
            "^(10\\.|172\\.(1[6-9]|2\\d|3[01])\\.|192\\.168\\.|127\\.|::1|0:0:0:0:0:0:0:1).*");

    private IpUtils() {}

    public static String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (PRIVATE_IP.matcher(remoteAddr).matches()) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return remoteAddr;
    }
}

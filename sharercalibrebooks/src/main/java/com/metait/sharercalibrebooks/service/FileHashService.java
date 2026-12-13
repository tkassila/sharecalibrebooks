package com.metait.sharercalibrebooks.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Computes and caches SHA-256 digests for book files keyed by path, size, and last-modified time.
 */
public final class FileHashService {

    private record CacheKey(Path path, long size, long lastModifiedEpochMs) {
    }

    private final ConcurrentHashMap<CacheKey, String> cache = new ConcurrentHashMap<>();

    public String sha256Hex(Path filePath, long fileSize, long lastModifiedEpochMs) throws IOException {
        CacheKey key = new CacheKey(filePath.toAbsolutePath().normalize(), fileSize, lastModifiedEpochMs);
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        String computed = computeSha256(filePath);
        cache.put(key, computed);
        return computed;
    }

    public static String computeSha256(Path filePath) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(filePath)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public static String sha256Utf8(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = (text == null ? "" : text).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public void clearCache() {
        cache.clear();
    }
}

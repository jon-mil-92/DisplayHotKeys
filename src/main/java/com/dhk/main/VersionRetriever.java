/*
 * Display Hot Keys
 * Copyright © 2024-2026 Jonathan R. Miller
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of version 3 of the GNU
 * General Public License as published by the Free Software Foundation, together with the additional terms under section
 * 7 of that License in ADDITIONAL_TERMS.txt.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License and the additional terms along with this program in
 * LICENSE.txt and ADDITIONAL_TERMS.txt. If not, see <https://www.gnu.org/licenses/>.
 */
package com.dhk.main;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Retrieves the current version for the application and the latest released version from GitHub.
 *
 * @author Jonathan R. Miller
 */
public class VersionRetriever {

    /**
     * Reused across lookups because building one per call orphans its selector thread and connection pool.
     */
    private static HttpClient httpClient;

    /**
     * Last resolved latest version, or null until a lookup succeeds.
     */
    private static volatile String cachedLatestVersion;

    /**
     * Monotonic time the version was cached, which a time zone or clock change cannot shift.
     */
    private static volatile long cachedAtNanos;

    /**
     * Version text returned when a version cannot be resolved, which callers show in the selected language instead.
     */
    public static final String UNKNOWN_VERSION = "Unknown";

    /**
     * GitHub API endpoint that returns the latest release of the application.
     */
    private static final URI LATEST_RELEASE_URI = URI
            .create("https://api.github.com/repos/jon-mil-92/DisplayHotKeys/releases/latest");

    /**
     * Applies to both the connection and the request, which add together, so it stays short enough for an unreachable
     * endpoint to resolve the label quickly.
     */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Lifetime of a cached version, which keeps repeat lookups within GitHub's limit of 60 unauthenticated requests per
     * hour.
     */
    private static final long CACHE_TTL_NANOS = Duration.ofMinutes(5).toNanos();

    /**
     * Extracts the untrusted tag_name value from the release JSON, bounded to a safe length.
     */
    private static final Pattern TAG_NAME_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"\\\\]{1,32})\"");

    /**
     * Strict allow-list that the untrusted tag must match, so the returned version is always a sanitized
     * vMAJOR.MINOR.PATCH.
     */
    private static final Pattern VERSION_PATTERN = Pattern.compile("v\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}");

    /**
     * Default constructor for the {@link VersionRetriever} class.
     */
    public VersionRetriever() {
    }

    /**
     * Gets the current version of the app from the app properties resource.
     *
     * @return The current version of the application
     */
    public static String getVersion() {
        Properties props = new Properties();

        try (InputStream in = VersionRetriever.class.getResourceAsStream("/app.properties")) {
            if (in == null) {
                return UNKNOWN_VERSION;
            }

            props.load(in);

            return props.getProperty("app.version", UNKNOWN_VERSION);
        } catch (Throwable _) {
            return UNKNOWN_VERSION;
        }
    }

    /**
     * Gets the latest released version from the GitHub API, reusing a recently resolved result. Every failure resolves
     * to the unknown sentinel rather than throwing, so a caller never needs to guard the call. A lookup that reaches
     * the network blocks, so this must not run on the AWT event dispatching thread.
     *
     * @return The latest released version, or the unknown sentinel if it cannot be resolved
     */
    public static String getLatestVersion() {
        String cachedVersion = cachedLatestVersion;

        if (cachedVersion != null && System.nanoTime() - cachedAtNanos < CACHE_TTL_NANOS) {
            return cachedVersion;
        }

        // GitHub requires a User-Agent; the versioned Accept header pins a stable response shape
        HttpRequest request = HttpRequest.newBuilder(LATEST_RELEASE_URI).timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "DisplayHotKeys").GET().build();

        try {
            HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                return UNKNOWN_VERSION;
            }

            String latestVersion = sanitizeVersion(extractTagName(response.body()));

            // Only a resolved version is cached, so a transient failure is retried on the next lookup
            if (!UNKNOWN_VERSION.equals(latestVersion)) {
                cachedAtNanos = System.nanoTime();
                cachedLatestVersion = latestVersion;
            }

            return latestVersion;
        } catch (InterruptedException _) {
            // Sending clears the interrupt flag when it throws, so restore it rather than swallowing the interrupt
            Thread.currentThread().interrupt();

            return UNKNOWN_VERSION;
        } catch (Throwable _) {
            return UNKNOWN_VERSION;
        }
    }

    /**
     * Gets the shared client, creating it on first use so no connection resources are established until a lookup runs.
     *
     * @return The client used for every version lookup
     */
    private static synchronized HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
        }

        return httpClient;
    }

    /**
     * Extracts the raw, still-untrusted tag_name value from the release JSON without a JSON parser dependency.
     *
     * @param responseBody
     *            - The GitHub release JSON response body
     *
     * @return The captured tag_name value, or the unknown sentinel if none is present
     */
    private static String extractTagName(String responseBody) {
        Matcher matcher = TAG_NAME_PATTERN.matcher(responseBody);
        return matcher.find() ? matcher.group(1) : UNKNOWN_VERSION;
    }

    /**
     * Sanitizes an untrusted version string by admitting it only if it matches the strict "vMAJOR.MINOR.PATCH" form,
     * then strips the leading "v" so the result matches the app properties version format.
     *
     * @param version
     *            - The untrusted version string to validate
     *
     * @return The well-formed version without its leading "v", otherwise the unknown sentinel
     */
    private static String sanitizeVersion(String version) {
        return VERSION_PATTERN.matcher(version).matches() ? version.substring(1) : UNKNOWN_VERSION;
    }

}

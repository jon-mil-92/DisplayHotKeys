/*
 * Display Hot Keys
 * Copyright © 2024-2027 Jonathan R. Miller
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
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

/**
 * Retrieves the current version for the application, and queries GitHub for the latest released version. Each query's
 * outcome is kept until the next one, and {@link UpdateChecker} alone decides when a query is sent.
 *
 * @author Jonathan R. Miller
 */
public class VersionRetriever {

    private HttpClient httpClient;
    private String latestVersion;
    private boolean connected;
    private long requestedWaitSeconds;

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
     * Longest wait for a connection, kept below the request timeout so a query that never connected is told apart from
     * one GitHub may have counted.
     */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);

    /**
     * Longest wait for the whole request, short enough for an unresponsive endpoint to resolve the label quickly.
     */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    /**
     * Request header that names the response format to send.
     */
    private static final String ACCEPT_HEADER = "Accept";

    /**
     * Response format to request, which is the one GitHub recommends for its API.
     */
    private static final String ACCEPTED_FORMAT = "application/vnd.github+json";

    /**
     * Request header that names the GitHub API version to answer with.
     */
    private static final String API_VERSION_HEADER = "X-GitHub-Api-Version";

    /**
     * GitHub API version to request, pinned so the shape of the response stays stable.
     */
    private static final String API_VERSION = "2022-11-28";

    /**
     * Request header that names the application, which GitHub requires.
     */
    private static final String USER_AGENT_HEADER = "User-Agent";

    /**
     * Name the application identifies itself to GitHub with.
     */
    private static final String USER_AGENT = "DisplayHotKeys";

    /**
     * HTTP status code of a response that holds the latest release.
     */
    private static final int HTTP_OK = 200;

    /**
     * HTTP status code GitHub refuses a query with, which it also uses once the rate limit is used up.
     */
    private static final int HTTP_FORBIDDEN = 403;

    /**
     * HTTP status code GitHub refuses a query with when too many were sent.
     */
    private static final int HTTP_TOO_MANY_REQUESTS = 429;

    /**
     * Response header holding the seconds to wait, which GitHub only sends with some refusals.
     */
    private static final String RETRY_AFTER_HEADER = "retry-after";

    /**
     * Response header holding how many requests are left until the rate limit resets.
     */
    private static final String RATE_LIMIT_REMAINING_HEADER = "x-ratelimit-remaining";

    /**
     * Response header holding when the rate limit resets, in seconds since the epoch.
     */
    private static final String RATE_LIMIT_RESET_HEADER = "x-ratelimit-reset";

    /**
     * Response header holding when the response was sent.
     */
    private static final String DATE_HEADER = "date";

    /**
     * Requests per hour left unused, since GitHub may report a slightly different remaining count in each response.
     */
    private static final long RESERVED_REQUESTS = 5;

    /**
     * Wait after a refusal that names no time, which is as long as GitHub's rate limit window.
     */
    private static final long DEFAULT_REFUSAL_WAIT_SECONDS = Duration.ofHours(1).toSeconds();

    /**
     * Longest wait accepted from a response, so a malformed time cannot stop the queries for good.
     */
    private static final long MAX_WAIT_SECONDS = Duration.ofDays(1).toSeconds();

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
     * Queries GitHub for the latest released version and keeps the outcome for the getters. Every failure is kept as an
     * outcome rather than thrown. The query blocks, so this must not run on the AWT event dispatching thread.
     */
    void queryLatestVersion() {
        latestVersion = UNKNOWN_VERSION;
        requestedWaitSeconds = 0;

        // Anything that fails after connecting may have reached GitHub, so only a failed connection clears this
        connected = true;

        HttpRequest request = HttpRequest.newBuilder(LATEST_RELEASE_URI).timeout(REQUEST_TIMEOUT)
                .header(ACCEPT_HEADER, ACCEPTED_FORMAT).header(API_VERSION_HEADER, API_VERSION)
                .header(USER_AGENT_HEADER, USER_AGENT).GET().build();

        try {
            HttpResponse<String> response = httpClient().send(request, HttpResponse.BodyHandlers.ofString());
            requestedWaitSeconds = readRequestedWait(response);

            if (response.statusCode() == HTTP_OK) {
                latestVersion = sanitizeVersion(extractTagName(response.body()));
            }
        } catch (ConnectException | HttpConnectTimeoutException | SSLException _) {
            connected = false;
        } catch (InterruptedException _) {
            // Sending clears the interrupt flag when it throws, so restore it rather than swallowing the interrupt
            Thread.currentThread().interrupt();
        } catch (Throwable _) {
            // The outcome already describes a query that reached GitHub without resolving a version
        }
    }

    /**
     * Gets the version the last query resolved.
     *
     * @return The latest released version, or the unknown sentinel if the query did not resolve it
     */
    String getLatestVersion() {
        return latestVersion;
    }

    /**
     * Determines whether the last query connected, so GitHub may have counted it even when no version was resolved.
     *
     * @return True if the last query connected, otherwise false
     */
    boolean isConnected() {
        return connected;
    }

    /**
     * Gets how long GitHub's response to the last query asks to wait before the next one.
     *
     * @return The requested wait in seconds, or 0 if none was requested
     */
    long getRequestedWaitSeconds() {
        return requestedWaitSeconds;
    }

    /**
     * Gets the shared client, creating it on first use so no connection resources are established until a query runs.
     *
     * @return The client used for every version query
     */
    private HttpClient httpClient() {
        if (httpClient == null) {
            httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
        }

        return httpClient;
    }

    /**
     * Reads how long a response asks to wait before the next query, which is until the rate limit resets once it is
     * nearly used up or the query was refused.
     *
     * @param response
     *            - The GitHub response to read the rate limit headers of
     *
     * @return The requested wait in seconds, or 0 if the next query needs no wait
     */
    private long readRequestedWait(HttpResponse<String> response) {
        boolean refused = response.statusCode() == HTTP_FORBIDDEN || response.statusCode() == HTTP_TOO_MANY_REQUESTS;
        long retryAfterSeconds = readNumberHeader(response, RETRY_AFTER_HEADER);

        if (retryAfterSeconds > 0) {
            return Math.min(retryAfterSeconds, MAX_WAIT_SECONDS);
        }

        long remainingRequests = readNumberHeader(response, RATE_LIMIT_REMAINING_HEADER);

        if (!refused && (remainingRequests < 0 || remainingRequests > RESERVED_REQUESTS)) {
            return 0;
        }

        // Measured from the response's own time, so a wrong clock on this computer cannot shorten the wait
        long resetWaitSeconds = readNumberHeader(response, RATE_LIMIT_RESET_HEADER) - readResponseTime(response);

        if (resetWaitSeconds > 0) {
            return Math.min(resetWaitSeconds, MAX_WAIT_SECONDS);
        }

        return refused ? DEFAULT_REFUSAL_WAIT_SECONDS : 0;
    }

    /**
     * Reads a response header that holds a whole number.
     *
     * @param response
     *            - The response to read
     * @param headerName
     *            - The name of the header
     *
     * @return The number, or -1 if the header is missing or malformed
     */
    private long readNumberHeader(HttpResponse<String> response, String headerName) {
        try {
            return response.headers().firstValueAsLong(headerName).orElse(-1);
        } catch (NumberFormatException _) {
            return -1;
        }
    }

    /**
     * Reads when a response was sent, falling back to this computer's clock when the response does not tell.
     *
     * @param response
     *            - The response to read
     *
     * @return The time in seconds since the epoch
     */
    private long readResponseTime(HttpResponse<String> response) {
        try {
            String responseDate = response.headers().firstValue(DATE_HEADER).orElseThrow();

            return ZonedDateTime.parse(responseDate, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond();
        } catch (RuntimeException _) {
            return System.currentTimeMillis() / 1000;
        }
    }

    /**
     * Extracts the raw, still-untrusted tag_name value from the release JSON without a JSON parser dependency.
     *
     * @param responseBody
     *            - The GitHub release JSON response body
     *
     * @return The captured tag_name value, or the unknown sentinel if none is present
     */
    private String extractTagName(String responseBody) {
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
    static String sanitizeVersion(String version) {
        return VERSION_PATTERN.matcher(version).matches() ? version.substring(1) : UNKNOWN_VERSION;
    }

}

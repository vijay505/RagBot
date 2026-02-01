package dev.nano.sbot.integration.valueedge.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nano.sbot.integration.valueedge.model.ValueEdgeTicket;
import dev.nano.sbot.integration.valueedge.model.ValueEdgeComment;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import dev.nano.sbot.model.Credential;
import dev.nano.sbot.model.CredentialProvider;
import dev.nano.sbot.service.CredentialService;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Implementation of ValueEdgeService connecting to ALM Octane / Value Edge REST API.
 * Provides defect search, ticket creation, and error pattern matching capabilities.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ValueEdgeServiceImpl implements ValueEdgeService {

    private static final Logger log = LoggerFactory.getLogger(ValueEdgeServiceImpl.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    // Default user ID for credential lookups (should match frontend default)
    private static final String DEFAULT_USER = "default-user";

    @Autowired
    private CredentialService credentialService;

    @Value("${valueedge.base-url:https://internal.almoctane.com}")
    private String valueEdgeBaseUrl;

    @Value("${valueedge.client-id:}")
    private String clientId;

    @Value("${valueedge.client-secret:}")
    private String clientSecret;

    @Value("${valueedge.shared-space-id:}")
    private String sharedSpaceId;

    @Value("${valueedge.workspace-id:}")
    private String workspaceId;

    // Cached session cookie after authentication
    private volatile String sessionCookie;

    // Regex to identify Value Edge / Octane URLs
    // Matches standard Octane UI and API patterns independently of domain name
    // Support: .../ui/...&id=123, .../entity/123, .../work_items/123
    private static final Pattern VALUE_EDGE_URL_PATTERN = Pattern.compile(
            "https?://.*(?:/ui|/entity|/work_items)(?:.*[?&#]entityType=([a-z_]+))?.*(?:[?&]id=|[?&]entityId=|/)([0-9]+)",
            Pattern.CASE_INSENSITIVE);

    // Matches "Issue 12345", "Defect 12345", "User Story 12345", "Feature 12345",
    // "ID 12345"
    private static final Pattern ISSUE_ID_PATTERN = Pattern.compile(
            "(?:Issue|Defect|User Story|Feature|ID)\\s+(\\d+)",
            Pattern.CASE_INSENSITIVE);

    @Override
    public boolean isValueEdgeUrl(String url) {
        if (url == null)
            return false;
        // User specified "valueedge" might not be in the URL, but "almoctane" likely
        // is.
        // Also fallback to the pattern match which checks for ID structure.
        return url.toLowerCase().contains("almoctane") || VALUE_EDGE_URL_PATTERN.matcher(url).find();
    }

    @Override
    public Optional<String> extractTicketId(String url) {
        if (url == null)
            return Optional.empty();
        Matcher matcher = VALUE_EDGE_URL_PATTERN.matcher(url);
        if (matcher.find()) {
            // Group 2 is the numeric ID
            String id = matcher.group(2);
            return Optional.ofNullable(id);
        }
        return Optional.empty();
    }

    @Override
    public java.util.List<String> extractTicketIdsFromText(String text) {
        if (text == null || text.isEmpty())
            return Collections.emptyList();

        java.util.List<String> ids = new java.util.ArrayList<>();
        Matcher matcher = ISSUE_ID_PATTERN.matcher(text);
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    @Override
    public java.util.List<String> extractTicketIdsFromUrls(String text) {
        if (text == null || text.isEmpty())
            return Collections.emptyList();

        java.util.List<String> ids = new java.util.ArrayList<>();
        Matcher matcher = VALUE_EDGE_URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String id = matcher.group(2); // Group 2 is the numeric ID
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    @Override
    public ValueEdgeTicket getTicket(String ticketId) {
        log.info("Fetching Value Edge ticket: {} from {}", ticketId, valueEdgeBaseUrl);

        // Check if credentials are configured
        List<String> missingParams = getMissingConfiguration();
        if (!missingParams.isEmpty()) {
            log.warn(
                    "Value Edge credentials not configured. Missing: {}. Returning mock data. Set VALUEEDGE_CLIENT_ID, VALUEEDGE_CLIENT_SECRET, VALUEEDGE_SHARED_SPACE_ID, VALUEEDGE_WORKSPACE_ID in application.yml or environment variables.",
                    missingParams);
            return createMockTicket(ticketId);
        }

        try {
            // Authenticate if needed - synchronizing to avoid multiple simultaneous auth
            // calls
            synchronized (this) {
                if (sessionCookie == null) {
                    authenticate();
                }
            }

            // Parallelialize probing for entity types to find which one contains the ticket
            // Start fetching comments in parallel immediately
            CompletableFuture<List<ValueEdgeComment>> commentsFuture = CompletableFuture
                    .supplyAsync(() -> fetchComments(ticketId));

            // Try different work item types since we don't know the type from the ID alone
            CompletableFuture<ValueEdgeTicket> wiFuture = CompletableFuture
                    .supplyAsync(() -> fetchWorkItem(ticketId, "work_items"));
            CompletableFuture<ValueEdgeTicket> featureFuture = CompletableFuture
                    .supplyAsync(() -> fetchWorkItem(ticketId, "features"));
            CompletableFuture<ValueEdgeTicket> storyFuture = CompletableFuture
                    .supplyAsync(() -> fetchWorkItem(ticketId, "user_stories"));
            CompletableFuture<ValueEdgeTicket> defectFuture = CompletableFuture
                    .supplyAsync(() -> fetchWorkItem(ticketId, "defects"));

            // Wait for any of them to return a valid ticket
            ValueEdgeTicket ticket = null;
            try {
                // We want the first non-null result.
                // CompletableFuture.anyOf doesn't help because it returns the first one to
                // COMPLETE, even if null.
                // We'll use a safer approach: wait for each but in their parallel order of
                // likelihood.
                // Actually, the current allOf helper I added is okay if we use it correctly.

                List<CompletableFuture<ValueEdgeTicket>> probes = List.of(wiFuture, featureFuture, storyFuture,
                        defectFuture);

                for (int i = 0; i < 30; i++) { // Poll for 15 seconds max
                    for (var probe : probes) {
                        if (probe.isDone() && probe.get() != null) {
                            ticket = probe.get();
                            break;
                        }
                    }
                    if (ticket != null)
                        break;
                    Thread.sleep(500);
                }
            } catch (Exception e) {
                log.warn("Error probing entity types for {}: {}", ticketId, e.getMessage());
            }

            if (ticket == null) {
                log.warn("Could not find ticket {} in any entity type. Returning mock.", ticketId);
                return createMockTicket(ticketId);
            }

            // Merge comments into the ticket
            try {
                List<ValueEdgeComment> comments = commentsFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
                ticket.setComments(comments);
                log.info("Successfully fetched ticket: '{}' with {} comments",
                        ticket.getTitle(), comments != null ? comments.size() : 0);
            } catch (Exception e) {
                log.warn("Error fetching comments for ticket {}: {}", ticketId, e.getMessage());
                ticket.setComments(new ArrayList<>());
            }
            return ticket;

        } catch (Exception e) {
            log.error("Failed to fetch Value Edge ticket {}: {}", ticketId, e.getMessage(), e);
            return createMockTicket(ticketId);
        }
    }

    /**
     * Authenticate with Value Edge API using client credentials.
     * Synchronized to prevent multiple threads from authenticating simultaneously.
     */
    private synchronized void authenticate() throws Exception {
        String authUrl = valueEdgeBaseUrl + "/authentication/sign_in";
        log.info("Authenticating to Value Edge: {}", authUrl);

        // Resolve credentials from CredentialService or application.yaml
        String[] creds = resolveCredentials();
        String effectiveClientId = creds[0];
        String effectiveClientSecret = creds[1];

        if (effectiveClientId == null || effectiveClientSecret == null) {
            throw new IllegalStateException("ValueEdge credentials not configured. Please set credentials in UI or application.yaml");
        }

        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .setResponseTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .build();

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build()) {

            HttpPost request = new HttpPost(authUrl);
            request.setHeader("Content-Type", "application/json");
            request.setHeader("HPECLIENTTYPE", "IT_PRIVATE");
            request.setHeader("Accept", "application/json");

            // ALM Octane uses client_id/client_secret in JSON body
            String authBody = String.format("{\"client_id\":\"%s\",\"client_secret\":\"%s\"}", effectiveClientId, effectiveClientSecret);
            request.setEntity(new StringEntity(authBody, ContentType.APPLICATION_JSON));

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();
                if (statusCode == 200) {
                    // Extract all session cookies (LWSSO_COOKIE_KEY, etc.)
                    var cookieHeaders = response.getHeaders("Set-Cookie");
                    if (cookieHeaders != null && cookieHeaders.length > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (var header : cookieHeaders) {
                            String rawCookie = header.getValue();
                            String cookiePart = rawCookie.contains(";") ? rawCookie.substring(0, rawCookie.indexOf(";"))
                                    : rawCookie;
                            if (sb.length() > 0)
                                sb.append("; ");
                            sb.append(cookiePart.trim());
                        }
                        sessionCookie = sb.toString();
                        log.info("Value Edge authentication successful. Captured cookies: {}", sessionCookie);
                    } else {
                        log.warn("Authentication succeeded but no Set-Cookie headers returned");
                    }
                } else {
                    String body = EntityUtils.toString(response.getEntity());
                    log.error("Value Edge authentication failed: {} - {}", statusCode, body);
                    throw new RuntimeException("Authentication failed: " + statusCode);
                }
            }
        }
    }

    /**
     * Fetch a work item from Value Edge API
     */
    private ValueEdgeTicket fetchWorkItem(String ticketId, String entityType) {
        return fetchWorkItem(ticketId, entityType, 0);
    }

    /**
     * Fetch a work item from Value Edge API with limited retries for 401
     */
    private ValueEdgeTicket fetchWorkItem(String ticketId, String entityType, int retryCount) {
        if (retryCount > 1) {
            log.error("Aborting fetchWorkItem for {}/{} after {} retries due to persistent 401", entityType, ticketId,
                    retryCount);
            return null;
        }
        // ALM Octane API:
        // /api/shared_spaces/{sharedSpaceId}/workspaces/{workspaceId}/{entityType}/{id}
        // Removed acceptance_criteria as it varies by entity type and causes 400 errors
        String apiUrl = String.format(
                "%s/api/shared_spaces/%s/workspaces/%s/%s/%s?fields=name,description",
                valueEdgeBaseUrl, sharedSpaceId, workspaceId, entityType, ticketId);

        log.debug("Fetching {} from: {}", entityType, apiUrl);

        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .setResponseTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .build();

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build()) {

            HttpGet request = new HttpGet(apiUrl);
            // request.setHeader("Content-Type", "application/json"); // Not needed for GET
            request.setHeader("HPECLIENTTYPE", "IT_PRIVATE"); // Restored as per user's working curl
            request.setHeader("Accept", "application/json");
            if (sessionCookie != null) {
                request.setHeader("Cookie", sessionCookie);
            }

            final String usedCookie = sessionCookie;

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();
                if (statusCode == 200) {
                    String body = EntityUtils.toString(response.getEntity());
                    ValueEdgeTicket ticket = parseTicketResponse(body, ticketId);
                    if (ticket != null) {
                        String descPreview = ticket.getDescription() != null
                                ? (ticket.getDescription().length() > 50
                                        ? ticket.getDescription().substring(0, 50) + "..."
                                        : ticket.getDescription())
                                : "No description";
                        log.info("Successfully fetched {} {}: '{}' (Desc: {})",
                                entityType, ticketId, ticket.getTitle(), descPreview);
                    }
                    return ticket;
                } else if (statusCode == 404) {
                    // Not found in this entity type, this is expected during probing
                    log.debug("{} {} not found (404)", entityType, ticketId);
                    return null;
                } else if (statusCode == 401) {
                    // Session expired, re-authenticate if the cookie hasn't changed since we sent
                    // the request
                    synchronized (this) {
                        if (usedCookie == null || (sessionCookie != null && usedCookie.equals(sessionCookie))) {
                            log.warn("Session expired (attempt {}), re-authenticating for {}/{}...", retryCount + 1,
                                    entityType, ticketId);
                            sessionCookie = null;
                            try {
                                authenticate();
                            } catch (Exception authEx) {
                                log.error("Re-authentication failed for {}/{}: {}", entityType, ticketId,
                                        authEx.getMessage());
                                return null;
                            }
                        } else if (sessionCookie == null) {
                            log.info("Another thread is currently re-authenticating. Waiting...");
                            // This thread will retry with the cookie obtained by the other thread
                        } else {
                            log.info("Session already refreshed by another thread, retrying {}/{} with new cookie.",
                                    entityType, ticketId);
                        }
                    }
                    return fetchWorkItem(ticketId, entityType, retryCount + 1); // Retry
                } else if (statusCode == 400 && apiUrl.contains("?fields=")) {
                    // If we get a 400 and we were requesting specific fields,
                    // retry without fields as some entity types may not support them.
                    log.debug("Probing {} {} with fields failed (400), retrying without fields...", entityType,
                            ticketId);
                    String baseUrlWithoutFields = apiUrl.substring(0, apiUrl.indexOf("?"));
                    return fetchWorkItemByUrl(ticketId, entityType, baseUrlWithoutFields, retryCount);
                } else {
                    String errorBody = EntityUtils.toString(response.getEntity());
                    log.debug("Probing {} {} failed with status {}. Body: {}", entityType, ticketId, statusCode,
                            errorBody);
                    return null;
                }
            }
        } catch (Exception e) {
            log.error("Error fetching {}/{}: {}", entityType, ticketId, e.getMessage());
            return null;
        }
    }

    /**
     * Helper to fetch by a specific URL (used for fallback when fields fail)
     */
    private ValueEdgeTicket fetchWorkItemByUrl(String ticketId, String entityType, String url, int retryCount) {
        log.debug("Fallback fetch for {} from: {}", entityType, url);
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .setResponseTimeout(Timeout.of(30, TimeUnit.SECONDS))
                .build();

        try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {
            HttpGet request = new HttpGet(url);
            request.setHeader("HPECLIENTTYPE", "IT_PRIVATE");
            request.setHeader("Accept", "application/json");
            if (sessionCookie != null) {
                request.setHeader("Cookie", sessionCookie);
            }

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();
                if (statusCode == 200) {
                    String body = EntityUtils.toString(response.getEntity());
                    ValueEdgeTicket ticket = parseTicketResponse(body, ticketId);
                    if (ticket != null) {
                        log.info("Fallback fetch successful for {}/{}", entityType, ticketId);
                    }
                    return ticket;
                } else {
                    log.debug("Fallback fetch for {}/{} returned status {}", entityType, ticketId, statusCode);
                }
            }
        } catch (Exception e) {
            log.warn("Fallback fetch failed for {}/{}: {}", entityType, ticketId, e.getMessage());
        }
        return null;
    }

    /**
     * Parse ALM Octane API response into ValueEdgeTicket
     */
    private ValueEdgeTicket parseTicketResponse(String json, String ticketId) {
        try {
            JsonNode root = objectMapper.readTree(json);

            ValueEdgeTicket ticket = new ValueEdgeTicket();
            ticket.setId(ticketId);
            String title = getJsonText(root, "name");
            ticket.setTitle(title != null ? title : "Ticket " + ticketId);
            ticket.setDescription(getJsonText(root, "description"));

            // Phase/Status
            JsonNode phase = root.get("phase");
            if (phase != null && phase.has("name")) {
                ticket.setStatus(phase.get("name").asText());
            }

            // Priority
            JsonNode priority = root.get("priority");
            if (priority != null && priority.has("name")) {
                ticket.setPriority(priority.get("name").asText());
            }

            // Acceptance Criteria (custom field - may vary)
            String acceptanceCriteria = getJsonText(root, "user_acceptance_tests");
            if (acceptanceCriteria == null || acceptanceCriteria.isEmpty()) {
                acceptanceCriteria = getJsonText(root, "acceptance_criteria");
            }
            if (acceptanceCriteria == null || acceptanceCriteria.isEmpty()) {
                acceptanceCriteria = getJsonText(root, "acceptance_criteria_udf");
            }
            ticket.setAcceptanceCriteria(acceptanceCriteria);

            // Comments are now handled in the main getTicket flow for better
            // parallelization
            return ticket;
        } catch (Exception e) {
            log.error("Failed to parse ticket response: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Fetch comments from Value Edge API for a specific work item
     */
    private List<ValueEdgeComment> fetchComments(String ticketId) {
        try {
            // Query format: query="owner_work_item EQ {id EQ ^<ticketId>^}"
            // Using the exact syntax from user's working curl: id EQ ^...^
            String query = String.format("\"owner_work_item EQ {id EQ ^%s^}\"", ticketId);
            // Use %20 instead of + to match user's working curl exactly
            String encodedQuery = java.net.URLEncoder.encode(query, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("+", "%20");

            String apiUrl = String.format("%s/api/shared_spaces/%s/workspaces/%s/comments?query=%s&fields=text,author",
                    valueEdgeBaseUrl, sharedSpaceId, workspaceId, encodedQuery);

            log.info("Fetching comments using user-verified URL: {}", apiUrl);

            log.debug("Fetching comments from: {}", apiUrl);

            RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(10, TimeUnit.SECONDS))
                    .setResponseTimeout(Timeout.of(10, TimeUnit.SECONDS))
                    .build();

            try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {
                HttpGet request = new HttpGet(apiUrl);
                // request.setHeader("Content-Type", "application/json"); // Not needed for GET
                request.setHeader("HPECLIENTTYPE", "IT_PRIVATE"); // Restored as per user's working curl
                request.setHeader("Accept", "application/json");
                if (sessionCookie != null) {
                    request.setHeader("Cookie", sessionCookie);
                }

                try (CloseableHttpResponse response = httpClient.execute(request)) {
                    int statusCode = response.getCode();
                    if (statusCode == 200) {
                        String body = EntityUtils.toString(response.getEntity());
                        JsonNode root = objectMapper.readTree(body);
                        JsonNode data = root.get("data");

                        List<ValueEdgeComment> comments = new ArrayList<>();
                        if (data != null && data.isArray()) {
                            for (JsonNode node : data) {
                                String text = getJsonText(node, "text");

                                String authorName = "Unknown";
                                JsonNode authorNode = node.get("author");
                                if (authorNode != null && authorNode.has("name")) {
                                    authorName = authorNode.get("name").asText();
                                }

                                String creationTimeStr = getJsonText(node, "creation_time");
                                java.time.Instant creationTime = null;
                                if (creationTimeStr != null) {
                                    try {
                                        creationTime = java.time.Instant.parse(creationTimeStr);
                                    } catch (Exception ignored) {
                                    }
                                }

                                comments.add(new ValueEdgeComment(authorName, text, creationTime));
                            }
                        }
                        log.info("Fetched {} comments for ticket {}", comments.size(), ticketId);
                        return comments;
                    } else {
                        String errorBody = EntityUtils.toString(response.getEntity());
                        log.warn("Failed to fetch comments for ticket {}: HTTP {} - Response: {}", ticketId, statusCode,
                                errorBody);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to fetch comments for ticket {}: {}", ticketId, e.getMessage());
        }
        return Collections.emptyList();
    }

    private String getJsonText(JsonNode node, String field) {
        JsonNode fieldNode = node.get(field);
        if (fieldNode != null && !fieldNode.isNull()) {
            return fieldNode.asText();
        }
        return null;
    }

    /**
     * Resolves ValueEdge credentials from CredentialService (UI-provided) or falls back to application.yaml.
     * The credential token format should be: "clientId:clientSecret" (colon-separated)
     * Returns [clientId, clientSecret] or [null, null] if not found
     */
    private String[] resolveCredentials() {
        // First, try to get credentials from CredentialService (saved via UI)
        try {
            String decryptedToken = credentialService.getDecryptedTokenByProvider(DEFAULT_USER, CredentialProvider.VALUEEDGE);
            if (decryptedToken != null && !decryptedToken.isBlank()) {
                log.info("Using ValueEdge credentials from CredentialService (UI-provided)");
                // The token format is "clientId:clientSecret"
                if (decryptedToken.contains(":")) {
                    String[] parts = decryptedToken.split(":", 2);
                    if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                        return parts;
                    }
                }
                // If token doesn't have the expected format, log a warning
                log.warn("ValueEdge token from CredentialService has unexpected format. Expected 'clientId:clientSecret'. Falling back to application.yaml");
            }
        } catch (Exception e) {
            log.debug("Could not retrieve ValueEdge credentials from CredentialService: {}", e.getMessage());
        }

        // Fall back to application.yaml values
        if (clientId != null && !clientId.isBlank() && clientSecret != null && !clientSecret.isBlank()) {
            log.debug("Using ValueEdge credentials from application.yaml");
            return new String[] { clientId, clientSecret };
        }

        return new String[] { null, null };
    }

    /**
     * Gets the effective clientId (from CredentialService or application.yaml)
     */
    private String getEffectiveClientId() {
        return resolveCredentials()[0];
    }

    /**
     * Gets the effective clientSecret (from CredentialService or application.yaml)
     */
    private String getEffectiveClientSecret() {
        return resolveCredentials()[1];
    }

    private List<String> getMissingConfiguration() {
        String[] creds = resolveCredentials();
        List<String> missing = new ArrayList<>();
        if (creds[0] == null || creds[0].isEmpty())
            missing.add("clientId");
        if (creds[1] == null || creds[1].isEmpty())
            missing.add("clientSecret");
        if (sharedSpaceId == null || sharedSpaceId.isEmpty())
            missing.add("sharedSpaceId");
        if (workspaceId == null || workspaceId.isEmpty())
            missing.add("workspaceId");
        return missing;
    }

    private ValueEdgeTicket createMockTicket(String ticketId) {
        ValueEdgeTicket ticket = new ValueEdgeTicket();
        ticket.setId(ticketId);
        ticket.setTitle("[REQUIREMENT_UNAVAILABLE] Ticket " + ticketId);
        ticket.setDescription(
                "AI SYSTEM NOTE: Requirements for ticket " + ticketId + " could not be retrieved from ValueEdge. " +
                        "With the provided info, the system cannot review this MR alignment. " +
                        "Recommendation: Please review this MR manually.");
        ticket.setAcceptanceCriteria("N/A - Review Manually");
        ticket.setStatus("Context Unavailable");
        ticket.setPriority("N/A");
        ticket.setComments(Collections.emptyList());
        return ticket;
    }

    @Override
    public void postComment(String ticketId, String comment) {
        log.info("Posting comment to Value Edge ticket: {}", ticketId);

        if (!getMissingConfiguration().isEmpty()) {
            log.warn("Value Edge config missing, skipping comment post.");
            return;
        }

        try {
            if (sessionCookie == null) {
                authenticate();
            }

            // API: POST /api/shared_spaces/<ss>/workspaces/<ws>/comments
            String apiUrl = String.format("%s/api/shared_spaces/%s/workspaces/%s/comments",
                    valueEdgeBaseUrl, sharedSpaceId, workspaceId);

            RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(30, TimeUnit.SECONDS))
                    .setResponseTimeout(Timeout.of(30, TimeUnit.SECONDS))
                    .build();

            try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {
                HttpPost request = new HttpPost(apiUrl);
                request.setHeader("Content-Type", "application/json");
                request.setHeader("HPECLIENTTYPE", "IT_PRIVATE");
                request.setHeader("Accept", "application/json");
                request.setHeader("Cookie", sessionCookie);

                // Body: Encapsulate in HTML for Octane
                // Using "work_item" generic type to link to Defect/User Story/etc
                String jsonBody = String.format(
                        "{\"text\":\"<html><body>%s</body></html>\",\"owner_work_item\":{\"type\":\"work_item\",\"id\":\"%s\"}}",
                        comment.replace("\"", "\\\"").replace("\n", "<br>"),
                        ticketId);

                request.setEntity(new StringEntity(jsonBody, ContentType.APPLICATION_JSON));

                try (CloseableHttpResponse response = httpClient.execute(request)) {
                    int statusCode = response.getCode();
                    if (statusCode == 201 || statusCode == 200) {
                        log.info("Successfully posted comment to Value Edge ticket {}", ticketId);
                    } else if (statusCode == 401) {
                        log.warn("Session expired during postComment, re-authenticating...");
                        sessionCookie = null;
                        authenticate();
                        // Retry once logic could be recursive, but let's avoid infinite loop for now
                        // In a real app we'd have a Retry mechanism.
                    } else {
                        String resp = EntityUtils.toString(response.getEntity());
                        log.error("Failed to post comment to Value Edge. Status: {}, Body: {}", statusCode, resp);
                    }
                }
            }
        } catch (Exception e) {
            log.error("Exception posting comment to Value Edge ticket {}: {}", ticketId, e.getMessage());
        }
    }

    @Override
    public ValueEdgeTicket getTicketByUrl(String url) {
        Optional<String> ticketIdOpt = extractTicketId(url);
        if (ticketIdOpt.isPresent()) {
            ValueEdgeTicket ticket = getTicket(ticketIdOpt.get());
            ticket.setWebUrl(url);
            return ticket;
        }
        // Fallback for demo if regex fails but it is a VE URL
        log.warn("Could not extract ID from URL: {}, returning generic mock", url);
        return new ValueEdgeTicket("UNKNOWN", "Unknown Ticket", "Could not parse ticket details from URL", url);
    }

    @Override
    public List<ValueEdgeTicket> searchWorkItems(String keywords) {
        return searchWorkItems(keywords, 10);
    }

    @Override
    public List<ValueEdgeTicket> searchWorkItems(String keywords, int maxResults) {
        log.info("Searching ValueEdge for work items matching: {}", keywords);
        
        List<String> missingParams = getMissingConfiguration();
        if (!missingParams.isEmpty()) {
            log.warn("ValueEdge credentials not configured. Missing: {}. Cannot search.", missingParams);
            return Collections.emptyList();
        }

        try {
            // Authenticate if needed
            synchronized (this) {
                if (sessionCookie == null) {
                    authenticate();
                }
            }

            // Search across multiple entity types in parallel
            // ALM Octane entity types for work items
            List<String> entityTypes = List.of(
                "defects",          // bugs/defects
                "stories",          // user stories
                "features",         // features
                "epics",            // epics
                "quality_stories",  // quality stories/test cases
                "work_items"        // generic catch-all
            );
            List<CompletableFuture<List<ValueEdgeTicket>>> searchFutures = new ArrayList<>();

            for (String entityType : entityTypes) {
                searchFutures.add(CompletableFuture.supplyAsync(() -> 
                    searchEntityType(keywords, entityType, maxResults)
                ));
            }

            // Collect all results
            List<ValueEdgeTicket> allResults = new ArrayList<>();
            for (CompletableFuture<List<ValueEdgeTicket>> future : searchFutures) {
                try {
                    List<ValueEdgeTicket> results = future.get(10, TimeUnit.SECONDS);
                    allResults.addAll(results);
                } catch (Exception e) {
                    log.warn("Search future failed: {}", e.getMessage());
                }
            }

            // Deduplicate by ID and limit results
            Map<String, ValueEdgeTicket> uniqueResults = new LinkedHashMap<>();
            for (ValueEdgeTicket ticket : allResults) {
                if (ticket != null && ticket.getId() != null) {
                    uniqueResults.putIfAbsent(ticket.getId(), ticket);
                }
            }

            List<ValueEdgeTicket> finalResults = new ArrayList<>(uniqueResults.values());
            if (finalResults.size() > maxResults) {
                finalResults = finalResults.subList(0, maxResults);
            }

            log.info("Found {} unique work items matching '{}'", finalResults.size(), keywords);
            return finalResults;

        } catch (Exception e) {
            log.error("Failed to search ValueEdge: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    /**
     * Search for work items related to a specific error from logs.
     * Uses error-specific extraction and ranking strategies.
     */
    @Override
    public List<ValueEdgeTicket> searchWorkItemsByError(String errorLog, int maxResults) {
        log.info("Searching ValueEdge for error matches");
        
        List<String> missingParams = getMissingConfiguration();
        if (!missingParams.isEmpty()) {
            log.warn("ValueEdge credentials not configured. Cannot search.");
            return Collections.emptyList();
        }

        try {
            synchronized (this) {
                if (sessionCookie == null) {
                    authenticate();
                }
            }

            // Extract error-specific keywords
            List<String> errorKeywords = extractErrorKeywords(errorLog);
            
            if (errorKeywords.isEmpty()) {
                log.warn("Could not extract meaningful keywords from error log");
                return Collections.emptyList();
            }
            
            log.info("Extracted error keywords: {}", errorKeywords);

            // Search across entity types (prioritize defects for errors)
            List<String> entityTypes = List.of("defects", "stories", "quality_stories");
            List<CompletableFuture<List<ValueEdgeTicket>>> searchFutures = new ArrayList<>();

            for (String entityType : entityTypes) {
                searchFutures.add(CompletableFuture.supplyAsync(() -> 
                    searchEntityTypeByError(errorKeywords, entityType, maxResults * 2) // Get more for ranking
                ));
            }

            // Collect all results
            List<ValueEdgeTicket> allResults = new ArrayList<>();
            for (CompletableFuture<List<ValueEdgeTicket>> future : searchFutures) {
                try {
                    List<ValueEdgeTicket> results = future.get(10, TimeUnit.SECONDS);
                    allResults.addAll(results);
                } catch (Exception e) {
                    log.warn("Error search future failed: {}", e.getMessage());
                }
            }

            // Deduplicate
            Map<String, ValueEdgeTicket> uniqueResults = new LinkedHashMap<>();
            for (ValueEdgeTicket ticket : allResults) {
                if (ticket != null && ticket.getId() != null) {
                    uniqueResults.putIfAbsent(ticket.getId(), ticket);
                }
            }

            // Rank by error similarity - returns top 5 or just 1 if perfect match
            List<ValueEdgeTicket> rankedResults = rankByErrorSimilarity(
                new ArrayList<>(uniqueResults.values()), 
                errorLog, 
                errorKeywords
            );

            log.info("Returning {} work items matching error (from {} total candidates)", 
                     rankedResults.size(), uniqueResults.size());
            return rankedResults;

        } catch (Exception e) {
            log.error("Failed to search ValueEdge by error: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    /**
     * Extract error-specific keywords with priority on exception names, class names, and error codes.
     * IMPORTANT: Avoids generic terms that cause false positives.
     */
    private List<String> extractErrorKeywords(String errorLog) {
        List<String> keywords = new ArrayList<>();
        
        // Blacklist of generic terms that cause false positives
        Set<String> genericTerms = Set.of(
            "exception", "error", "warning", "info", "debug", "trace",
            "null", "failed", "failure", "invalid", "timeout"
        );
        
        // 1. Extract FULL Exception/Error class names (highest priority) - must be compound names
        Pattern exceptionPattern = Pattern.compile("\\b([A-Z][a-zA-Z]+(?:Exception|Error))\\b");
        Matcher exMatcher = exceptionPattern.matcher(errorLog);
        Set<String> seenExceptions = new LinkedHashSet<>();
        while (exMatcher.find() && seenExceptions.size() < 2) {
            String match = exMatcher.group(1);
            // Only include if it's a real exception name (not just "Exception" or "Error")
            if (match.length() > 10 && !match.equalsIgnoreCase("Exception") && !match.equalsIgnoreCase("Error")) {
                seenExceptions.add(match);
            }
        }
        keywords.addAll(seenExceptions);
        
        // 2. Extract fully qualified class names and take just the class name
        Pattern fqClassPattern = Pattern.compile("\\b(?:[a-z][a-z0-9_]*\\.)+([A-Z][a-zA-Z0-9]+)\\b");
        Matcher fqMatcher = fqClassPattern.matcher(errorLog);
        Set<String> seenClasses = new LinkedHashSet<>();
        while (fqMatcher.find() && seenClasses.size() < 2) {
            String className = fqMatcher.group(1);
            // Skip common Java classes
            if (!className.matches("String|Integer|List|Map|Set|Object|Class")) {
                seenClasses.add(className);
            }
        }
        keywords.addAll(seenClasses);
        
        // 3. Extract CamelCase identifiers (method/class names)
        Pattern camelPattern = Pattern.compile("\\b([A-Z][a-z]+[A-Z][a-zA-Z]+)\\b");
        Matcher camelMatcher = camelPattern.matcher(errorLog);
        Set<String> seenCamel = new LinkedHashSet<>();
        while (camelMatcher.find() && seenCamel.size() < 2) {
            String match = camelMatcher.group(1);
            // Avoid duplicates from exception extraction
            if (!keywords.contains(match)) {
                seenCamel.add(match);
            }
        }
        keywords.addAll(seenCamel);
        
        // 4. Extract error codes (ERR-123, HTTP 500, etc.)
        Pattern codePattern = Pattern.compile("\\b(ERR[-_]?\\d+|HTTP\\s*\\d{3}|ERROR\\s*\\d+)\\b", 
                                             Pattern.CASE_INSENSITIVE);
        Matcher codeMatcher = codePattern.matcher(errorLog);
        while (codeMatcher.find() && keywords.size() < 6) {
            keywords.add(codeMatcher.group(1));
        }
        
        // 5. Extract distinctive technical terms (8+ chars, not noise)
        if (keywords.size() < 5) {
            Set<String> noiseWords = Set.of(
                "the", "and", "or", "is", "was", "to", "from", "in", "on", "at", 
                "for", "with", "a", "an", "of", "will", "after", "while", "been",
                "this", "that", "these", "those", "exception", "error", "null",
                "failed", "failure", "timeout", "warning", "info", "debug"
            );
            
            String cleaned = errorLog.replaceAll("[^a-zA-Z0-9\\s]", " ")
                                     .replaceAll("\\s+", " ");
            String[] words = cleaned.split("\\s+");
            
            for (String word : words) {
                if (keywords.size() >= 6) break;
                
                String lower = word.toLowerCase();
                if (word.length() >= 8 && 
                    !word.matches("\\d+") && 
                    !noiseWords.contains(lower) &&
                    !genericTerms.contains(lower) &&
                    !keywords.contains(word)) {
                    keywords.add(word);
                }
            }
        }
        
        log.debug("Extracted {} error keywords from log: {}", keywords.size(), keywords);
        return keywords;
    }

    /**
     * Search a specific entity type using error keywords with AND/OR logic.
     * Note: ALM Octane's description field is NOT filterable, so we search name only.
     */
    private List<ValueEdgeTicket> searchEntityTypeByError(List<String> errorKeywords, 
                                                           String entityType, 
                                                           int limit) {
        List<ValueEdgeTicket> results = new ArrayList<>();
        
        try {
            if (errorKeywords.isEmpty()) {
                return results;
            }
            
            // Build query: Use OR for all keywords (since description isn't filterable)
            // Note: AND (;) would be too restrictive when searching only names
            StringBuilder queryBuilder = new StringBuilder();
            
            int keywordCount = 0;
            for (String keyword : errorKeywords) {
                if (keywordCount >= 5) break; // Limit query complexity
                
                keyword = keyword.replace("'", "");
                if (keyword.isEmpty()) continue;
                
                if (queryBuilder.length() > 0) {
                    queryBuilder.append("||");  // OR in ALM Octane
                }
                queryBuilder.append("name='*").append(keyword).append("*'");
                keywordCount++;
            }
            
            if (queryBuilder.length() == 0) {
                return results;
            }
            
            String queryFilter = queryBuilder.toString();
            String fullQuery = "\"" + queryFilter + "\"";
            String encodedQuery = java.net.URLEncoder.encode(fullQuery, StandardCharsets.UTF_8);
            
            String apiUrl = String.format(
                    "%s/api/shared_spaces/%s/workspaces/%s/%s?query=%s&limit=%d&fields=id,name,description,phase,priority",
                    valueEdgeBaseUrl, sharedSpaceId, workspaceId, entityType, encodedQuery, limit);

            log.debug("Error search in {} with {} keywords: {}", entityType, errorKeywords.size(), 
                     errorKeywords.stream().limit(3).collect(java.util.stream.Collectors.joining(", ")));

            RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(15, TimeUnit.SECONDS))
                    .setResponseTimeout(Timeout.of(15, TimeUnit.SECONDS))
                    .build();

            try (CloseableHttpClient httpClient = HttpClients.custom()
                    .setDefaultRequestConfig(requestConfig)
                    .build()) {

                HttpGet request = new HttpGet(apiUrl);
                request.setHeader("HPECLIENTTYPE", "IT_PRIVATE");
                request.setHeader("Accept", "application/json");
                if (sessionCookie != null) {
                    request.setHeader("Cookie", sessionCookie);
                }

                final String usedCookie = sessionCookie;

                try (CloseableHttpResponse response = httpClient.execute(request)) {
                    int statusCode = response.getCode();
                    String body = EntityUtils.toString(response.getEntity());
                    
                    if (statusCode == 200) {
                        results = parseSearchResults(body, entityType);
                        log.debug("Found {} error matches in {}", results.size(), entityType);
                    } else if (statusCode == 401) {
                        // Session expired - retry with new auth
                        synchronized (this) {
                            if (usedCookie == null || (sessionCookie != null && usedCookie.equals(sessionCookie))) {
                                log.warn("Session expired during error search, re-authenticating...");
                                sessionCookie = null;
                                try {
                                    authenticate();
                                    // Retry once
                                    return searchEntityTypeByError(errorKeywords, entityType, limit);
                                } catch (Exception authEx) {
                                    log.error("Re-authentication failed: {}", authEx.getMessage());
                                }
                            }
                        }
                    } else {
                        log.debug("Error search in {} returned status {}. Response: {}", 
                                 entityType, statusCode, body.length() > 200 ? body.substring(0, 200) : body);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Error searching {} by error keywords: {}", entityType, e.getMessage());
        }
        
        return results;
    }

    /**
     * Rank tickets by similarity to the original error.
     * Returns top 5 ranked tickets, or just the perfect match if score >= PERFECT_MATCH_THRESHOLD.
     * IMPORTANT: Requires at least 2 specific keyword matches to consider a "perfect match".
     */
    private static final int PERFECT_MATCH_THRESHOLD = 300; // Higher threshold to reduce false positives
    private static final int MIN_KEYWORD_MATCHES = 2; // Require multiple keyword matches
    
    private List<ValueEdgeTicket> rankByErrorSimilarity(List<ValueEdgeTicket> tickets, 
                                                          String originalError,
                                                          List<String> keywords) {
        // Calculate scores and store them
        Map<ValueEdgeTicket, Integer> scoreMap = new LinkedHashMap<>();
        for (ValueEdgeTicket ticket : tickets) {
            int score = calculateErrorMatchScore(ticket, keywords);
            scoreMap.put(ticket, score);
        }
        
        // Sort by score descending
        List<ValueEdgeTicket> sorted = tickets.stream()
                .sorted((t1, t2) -> Integer.compare(scoreMap.getOrDefault(t2, 0), scoreMap.getOrDefault(t1, 0)))
                .collect(java.util.stream.Collectors.toList());
        
        if (sorted.isEmpty()) {
            return sorted;
        }
        
        // Check for perfect match - if top score is very high, return only that one
        int topScore = scoreMap.getOrDefault(sorted.get(0), 0);
        if (topScore >= PERFECT_MATCH_THRESHOLD) {
            log.info("Perfect match found with score {}: {} #{}", 
                     topScore, sorted.get(0).getTitle(), sorted.get(0).getId());
            return Collections.singletonList(sorted.get(0));
        }
        
        // Return top 5 ranked results
        int limit = Math.min(5, sorted.size());
        log.info("Returning top {} ranked tickets (top score: {})", limit, topScore);
        return sorted.subList(0, limit);
    }

    /**
     * Calculate relevance score for error matching.
     * Returns score and number of distinct keyword matches.
     */
    private int calculateErrorMatchScore(ValueEdgeTicket ticket, List<String> keywords) {
        int score = 0;
        int matchCount = 0;
        String title = ticket.getTitle() != null ? ticket.getTitle().toLowerCase() : "";
        String desc = ticket.getDescription() != null ? ticket.getDescription().toLowerCase() : "";
        
        // Generic terms that should NOT contribute to high scores
        Set<String> genericTerms = Set.of(
            "exception", "error", "warning", "null", "failed", "failure", "timeout"
        );
        
        for (int i = 0; i < keywords.size(); i++) {
            String kw = keywords.get(i).toLowerCase();
            String originalKw = keywords.get(i);
            
            // Skip generic terms for scoring
            if (genericTerms.contains(kw)) {
                continue;
            }
            
            boolean matched = false;
            
            // Full Exception names get highest priority (must be specific, not just "Exception")
            if (originalKw.matches("[A-Z][a-zA-Z]+(?:Exception|Error)") && originalKw.length() > 10) {
                if (title.contains(kw)) { score += 100; matched = true; }
                if (desc.contains(kw)) { score += 50; matched = true; }
            } 
            // CamelCase identifiers (class/method names like AcSoapConnection)
            else if (originalKw.matches(".*[a-z][A-Z].*")) {
                if (title.contains(kw)) { score += 75; matched = true; }
                if (desc.contains(kw)) { score += 30; matched = true; }
            }
            // Error codes
            else if (kw.matches("(?i)err[-_]?\\d+|http\\s*\\d{3}")) {
                if (title.contains(kw)) { score += 80; matched = true; }
                if (desc.contains(kw)) { score += 40; matched = true; }
            }
            // Regular keywords (but only if specific enough)
            else if (kw.length() >= 6) {
                if (title.contains(kw)) { score += 15; matched = true; }
                if (desc.contains(kw)) { score += 8; matched = true; }
            }
            
            if (matched) matchCount++;
            
            // Earlier keywords are more important (weighted by position)
            int positionWeight = keywords.size() - i;
            if (matched) score += positionWeight * 2;
        }
        
        // Penalty: If fewer than MIN_KEYWORD_MATCHES, reduce score significantly
        if (matchCount < MIN_KEYWORD_MATCHES) {
            score = score / 3; // Heavily penalize single-keyword matches
        }
        
        // Bonus for defects (errors typically logged as defects)
        if (ticket.getStatus() != null && ticket.getStatus().toLowerCase().contains("defect")) {
            score += 15;
        }
        
        // Bonus for high priority items
        if (ticket.getPriority() != null && 
            (ticket.getPriority().toLowerCase().contains("high") || 
             ticket.getPriority().toLowerCase().contains("critical"))) {
            score += 10;
        }
        
        return score;
    }

    /**
     * Search a specific entity type in ValueEdge.
     * ALM Octane API supports text search via query parameter.
     */
    private List<ValueEdgeTicket> searchEntityType(String keywords, String entityType, int limit) {
        List<ValueEdgeTicket> results = new ArrayList<>();
        
        try {
            // Clean and prepare keywords for search
            // ALM Octane query syntax: query="name='*term*'||name='*term2*'"
            // Single quotes around values, || for OR, * for wildcards
            // Note: description field is NOT filterable in ALM Octane, only name is searchable
            // Strategy: Extract individual meaningful words and search for each separately
            String[] terms = keywords.split("\\|");
            Set<String> uniqueKeywords = new LinkedHashSet<>(); // Preserve order, remove duplicates
            
            for (String term : terms) {
                if (term == null || term.trim().isEmpty()) continue;
                
                // Extract individual keywords from the error message
                List<String> extracted = extractIndividualKeywords(term.trim());
                uniqueKeywords.addAll(extracted);
                
                // Limit total keywords to prevent query from getting too long
                if (uniqueKeywords.size() >= 5) break;
            }
            
            if (uniqueKeywords.isEmpty()) {
                log.debug("No valid keywords to search for in {}", entityType);
                return results;
            }
            
            // Build query with each keyword as a separate OR condition
            StringBuilder queryBuilder = new StringBuilder();
            int termCount = 0;
            for (String keyword : uniqueKeywords) {
                if (termCount >= 5) break; // Limit to 5 terms
                
                // Escape single quotes
                keyword = keyword.replace("'", "");
                
                if (queryBuilder.length() > 0) {
                    queryBuilder.append("||");  // ALM Octane uses || for OR
                }
                // ALM Octane filter syntax: name='*keyword*' (description is not filterable)
                queryBuilder.append("name='*").append(keyword).append("*'");
                termCount++;
            }
            
            String queryFilter = queryBuilder.toString();
            if (queryFilter.isEmpty()) {
                log.debug("No valid keywords to search for in {}", entityType);
                return results;
            }
            
            // Encode the entire query parameter value including outer quotes
            // ALM Octane API format: query="filter_expression"
            String fullQuery = "\"" + queryFilter + "\"";
            String encodedQuery = java.net.URLEncoder.encode(fullQuery, StandardCharsets.UTF_8);
            
            // ALM Octane search API:
            // GET /api/shared_spaces/{ss}/workspaces/{ws}/{entityType}?query={encoded_filter}&limit={limit}&fields=id,name,description
            String apiUrl = String.format(
                    "%s/api/shared_spaces/%s/workspaces/%s/%s?query=%s&limit=%d&fields=id,name,description",
                    valueEdgeBaseUrl, sharedSpaceId, workspaceId, entityType, encodedQuery, limit);

            log.debug("Searching {} with URL: {}", entityType, apiUrl);

            RequestConfig requestConfig = RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.of(15, TimeUnit.SECONDS))
                    .setResponseTimeout(Timeout.of(15, TimeUnit.SECONDS))
                    .build();

            try (CloseableHttpClient httpClient = HttpClients.custom()
                    .setDefaultRequestConfig(requestConfig)
                    .build()) {

                HttpGet request = new HttpGet(apiUrl);
                request.setHeader("HPECLIENTTYPE", "IT_PRIVATE");
                request.setHeader("Accept", "application/json");
                if (sessionCookie != null) {
                    request.setHeader("Cookie", sessionCookie);
                }

                try (CloseableHttpResponse response = httpClient.execute(request)) {
                    int statusCode = response.getCode();
                    String body = EntityUtils.toString(response.getEntity());
                    
                    if (statusCode == 200) {
                        results = parseSearchResults(body, entityType);
                        log.debug("Found {} results in {}", results.size(), entityType);
                    } else if (statusCode == 401) {
                        log.warn("Session expired during search, will retry on next call");
                        sessionCookie = null;
                    } else {
                        // Log the error response for debugging
                        log.debug("Search in {} returned status {}. Response: {}", entityType, statusCode, 
                                body.length() > 200 ? body.substring(0, 200) : body);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Error searching {}: {}", entityType, e.getMessage());
        }
        
        return results;
    }

    /**
     * Parse search results from ALM Octane API response.
     */
    private List<ValueEdgeTicket> parseSearchResults(String responseBody, String entityType) {
        List<ValueEdgeTicket> tickets = new ArrayList<>();
        
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode dataNode = root.get("data");
            
            if (dataNode != null && dataNode.isArray()) {
                for (JsonNode item : dataNode) {
                    ValueEdgeTicket ticket = new ValueEdgeTicket();
                    
                    String id = getJsonText(item, "id");
                    String name = getJsonText(item, "name");
                    String description = getJsonText(item, "description");
                    
                    ticket.setId(id);
                    ticket.setTitle(name != null ? name : "Untitled " + entityType);
                    ticket.setDescription(description != null ? description : "");
                    
                    // Build the web URL for this work item
                    // ALM Octane UI URL format: {base}/ui/?p={sharedSpaceId}/{workspaceId}#/entity-navigation?entityType={type}&id={id}
                    // Example: https://ot-internal.saas.microfocus.com/ui/?p=4001/14006#/entity-navigation?entityType=work_item&id=12345
                    String webUrl = String.format("%s/ui/?p=%s/%s#/entity-navigation?entityType=%s&id=%s",
                            valueEdgeBaseUrl, sharedSpaceId, workspaceId, 
                            entityType.replace("_", "_"), id);
                    ticket.setWebUrl(webUrl);
                    
                    // Set entity type as status for context
                    ticket.setStatus(entityType.replace("_", " "));
                    
                    tickets.add(ticket);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse search results: {}", e.getMessage());
        }
        
        return tickets;
    }

    /**
     * Extract simple, clean keywords from long error messages.
     * Returns 2-3 key words suitable for ValueEdge search.
     */
    private String extractSimpleKeywords(String errorMessage) {
        if (errorMessage == null || errorMessage.isEmpty()) {
            return "";
        }
        
        // Remove common noise words and special characters
        String cleaned = errorMessage
                .replaceAll("[^a-zA-Z0-9\\s]", " ")  // Remove special chars
                .replaceAll("\\b(the|and|or|is|was|to|from|in|on|at|for|with|a|an|of|error|exception|failed|null)\\b", " ")
                .replaceAll("\\s+", " ")
                .trim();
        
        // Split into words and take the first 2-3 meaningful words
        String[] words = cleaned.split("\\s+");
        StringBuilder result = new StringBuilder();
        int count = 0;
        
        for (String word : words) {
            // Skip short words and numbers
            if (word.length() < 4 || word.matches("\\d+")) {
                continue;
            }
            
            if (result.length() > 0) {
                result.append(" ");
            }
            result.append(word);
            count++;
            
            // Take at most 3 keywords
            if (count >= 3) {
                break;
            }
        }
        
        String finalResult = result.toString().trim();
        log.debug("Extracted keywords '{}' from '{}'", finalResult, 
                errorMessage.length() > 50 ? errorMessage.substring(0, 50) + "..." : errorMessage);
        
        return finalResult;
    }

    /**
     * Extract individual meaningful keywords from an error message.
     * Returns a list of individual words suitable for ValueEdge wildcard search.
     * E.g., "AcSoapConnection ReadFromSocket timeout" -> ["AcSoapConnection", "ReadFromSocket", "timeout"]
     */
    private List<String> extractIndividualKeywords(String errorMessage) {
        List<String> keywords = new ArrayList<>();
        
        if (errorMessage == null || errorMessage.isEmpty()) {
            return keywords;
        }
        
        // Remove special characters but keep camelCase and meaningful words
        String cleaned = errorMessage
                .replaceAll("[^a-zA-Z0-9\\s]", " ")  // Remove special chars
                .replaceAll("\\s+", " ")
                .trim();
        
        // Only filter true grammatical noise words - keep error-related terms!
        Set<String> noiseWords = Set.of(
                "the", "and", "or", "is", "was", "to", "from", "in", "on", "at", 
                "for", "with", "a", "an", "of", "will", "after", "while", "sec",
                "tries", "process", "http"
        );
        
        String[] words = cleaned.split("\\s+");
        
        for (String word : words) {
            String lower = word.toLowerCase();
            
            // Skip short words, numbers, and noise words
            if (word.length() < 5 || word.matches("\\d+") || noiseWords.contains(lower)) {
                continue;
            }
            
            // Prioritize CamelCase words (likely class names) - they're more distinctive
            if (word.matches(".*[a-z][A-Z].*") || word.matches("^[A-Z][a-z]+[A-Z].*")) {
                keywords.add(word);
            }
            // Also include long distinctive words
            else if (word.length() >= 8 && !noiseWords.contains(lower)) {
                keywords.add(word);
            }
            
            // Limit to 3 keywords per error message
            if (keywords.size() >= 3) {
                break;
            }
        }
        
        log.debug("Extracted individual keywords {} from '{}'", keywords,
                errorMessage.length() > 50 ? errorMessage.substring(0, 50) + "..." : errorMessage);
        
        return keywords;
    }
}

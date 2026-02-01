package dev.nano.sbot.integration.gitlab.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.nano.sbot.service.CredentialService;

/**
 * Service for loading documents from GitLab repositories using REST API.
 * Supports README files, wiki pages, individual files, and markdown content.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class GitLabDocumentLoader {

    private static final Logger log = LoggerFactory.getLogger(GitLabDocumentLoader.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    
    @Autowired
    private CredentialService credentialService;
    
    // Default user ID for credential lookups
    private static final String DEFAULT_USER = "default-user";
    
    // GitLab API URL patterns - updated to support nested namespaces/subgroups
    // Matches: https://gitlab.com/group/subgroup/project (any depth)
    private static final Pattern GITLAB_URL_PATTERN = Pattern.compile(
        "https?://([^/]+)/(.+?)(?:/)?$",
        Pattern.CASE_INSENSITIVE
    );
    
    // Matches: https://gitlab.com/group/subgroup/project/-/blob/branch/filepath
    private static final Pattern GITLAB_FILE_PATTERN = Pattern.compile(
        "https?://([^/]+)/(.+?)/-/blob/([^/]+)/(.+)",
        Pattern.CASE_INSENSITIVE
    );
    
    // Matches: https://gitlab.com/group/subgroup/project/-/wikis/Page-Title
    private static final Pattern GITLAB_WIKI_PATTERN = Pattern.compile(
        "https?://([^/]+)/(.+?)/-/wikis/(.+)",
        Pattern.CASE_INSENSITIVE
    );
    
    // Matches: https://gitlab.com/group/subgroup/project/-/merge_requests/123 (with optional /diffs or other suffixes)
    // Uses greedy match (.+) up to /-/merge_requests/ to capture full project path with nested groups
    private static final Pattern GITLAB_MR_PATTERN = Pattern.compile(
        "https?://([^/]+)/(.+)/-/merge_requests/(\\d+)(?:/[^?]*)?(?:\\?.*)?$",
        Pattern.CASE_INSENSITIVE
    );

    // Matches: https://gitlab.com/group/subgroup/project/-/commit/sha (with optional query params)
    // Uses greedy match (.+) up to /-/commit/ to capture full project path with nested groups
    private static final Pattern GITLAB_COMMIT_PATTERN = Pattern.compile(
        "https?://([^/]+)/(.+)/-/commit/([a-fA-F0-9]+)(?:\\?.*)?$",
        Pattern.CASE_INSENSITIVE
    );

    /**
     * Resolve credential ID to actual token
     */
    private String resolveToken(String providedToken) {
        log.info("Resolving GitLab token...");
        
        if (providedToken != null && providedToken.startsWith("credential:")) {
            String credentialId = providedToken.substring("credential:".length());
            log.info("Extracted credential ID: {}", credentialId);
            
            try {
                var credentialOpt = credentialService.getCredentialById(DEFAULT_USER, credentialId);
                if (credentialOpt.isPresent()) {
                    String decryptedToken = credentialService.getDecryptedToken(DEFAULT_USER, credentialId);
                    log.info("Successfully retrieved GitLab token");
                    return decryptedToken;
                } else {
                    log.warn("Credential NOT FOUND for ID: {}", credentialId);
                    return null;
                }
            } catch (Exception e) {
                log.error("Exception resolving credential: {}", credentialId, e);
                return null;
            }
        }
        
        // Handle case where token is just "credential" - try to find any GitLab credential
        if (providedToken != null && providedToken.equalsIgnoreCase("credential")) {
            log.info("Token is 'credential' keyword, looking for any GitLab credential");
            try {
                String decryptedToken = credentialService.getDecryptedTokenByProvider(DEFAULT_USER, 
                    dev.nano.sbot.model.CredentialProvider.GITLAB);
                if (decryptedToken != null) {
                    log.info("Found GitLab credential");
                    return decryptedToken;
                } else {
                    log.warn("No GitLab credential found for default user");
                    return null;
                }
            } catch (Exception e) {
                log.error("Exception looking up GitLab credential", e);
                return null;
            }
        }
        
        return providedToken;
    }

    /**
     * Add authentication headers to HTTP request
     */
    private void addAuthHeaders(org.apache.hc.core5.http.HttpRequest request, String providedToken) {
        String resolvedToken = resolveToken(providedToken);
        
        if (resolvedToken != null && !resolvedToken.trim().isEmpty()) {
            // GitLab uses Private-Token header for personal access tokens
            request.setHeader("PRIVATE-TOKEN", resolvedToken.trim());
            log.info("Using GitLab Private-Token authentication");
        } else {
            log.warn("No GitLab access token provided - request may fail for private repositories");
        }
    }

    /**
     * Parse GitLab URL to extract project path and determine content type
     */
    private GitLabUrlInfo parseGitLabUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            throw new IllegalArgumentException("URL cannot be null or empty");
        }

        // Check for file URL: https://gitlab.com/group/subgroup/project/-/blob/branch/filepath
        Matcher fileMatcher = GITLAB_FILE_PATTERN.matcher(url);
        if (fileMatcher.matches()) {
            String baseUrl = "https://" + fileMatcher.group(1);
            String projectPath = fileMatcher.group(2);  // Full project path including subgroups
            String branch = fileMatcher.group(3);
            String filePath = fileMatcher.group(4);
            
            // Strip query parameters from filePath if present
            if (filePath.contains("?")) {
                filePath = filePath.substring(0, filePath.indexOf("?"));
            }
            
            log.info("Detected FILE URL: projectPath={}, branch={}, filePath={}", projectPath, branch, filePath);
            return new GitLabUrlInfo(baseUrl, projectPath, "file", filePath, branch);
        }

        // Check for wiki URL: https://gitlab.com/group/subgroup/project/-/wikis/Page-Title
        Matcher wikiMatcher = GITLAB_WIKI_PATTERN.matcher(url);
        if (wikiMatcher.matches()) {
            String baseUrl = "https://" + wikiMatcher.group(1);
            String projectPath = wikiMatcher.group(2);  // Full project path including subgroups
            String wikiSlug = wikiMatcher.group(3);
            
            log.info("Detected WIKI URL: projectPath={}, wikiSlug={}", projectPath, wikiSlug);
            return new GitLabUrlInfo(baseUrl, projectPath, "wiki", wikiSlug, null);
        }

        // Check for MR URL
        Matcher mrMatcher = GITLAB_MR_PATTERN.matcher(url);
        if (mrMatcher.matches()) {
            String baseUrl = "https://" + mrMatcher.group(1);
            String projectPath = mrMatcher.group(2);
            String mrIid = mrMatcher.group(3);
            
            log.info("Detected MR URL: projectPath={}, mrIid={}", projectPath, mrIid);
            // We use filePath field to store mrIid for convenience
            return new GitLabUrlInfo(baseUrl, projectPath, "merge_request", mrIid, null);
        }

        // Check for Commit URL
        Matcher commitMatcher = GITLAB_COMMIT_PATTERN.matcher(url);
        if (commitMatcher.matches()) {
            String baseUrl = "https://" + commitMatcher.group(1);
            String projectPath = commitMatcher.group(2);
            String commitSha = commitMatcher.group(3);
            
            log.info("Detected COMMIT URL: projectPath={}, commitSha={}", projectPath, commitSha);
            // We use filePath field to store commitSha for convenience
            return new GitLabUrlInfo(baseUrl, projectPath, "commit", commitSha, null);
        }

        // Default: treat as repository URL, load README
        Matcher repoMatcher = GITLAB_URL_PATTERN.matcher(url);
        if (repoMatcher.matches()) {
            String baseUrl = "https://" + repoMatcher.group(1);
            String projectPath = repoMatcher.group(2);  // Full project path including subgroups
            
            log.info("Detected REPO URL: projectPath={}", projectPath);
            return new GitLabUrlInfo(baseUrl, projectPath, "readme", "README.md", "main");
        }

        throw new IllegalArgumentException("Could not parse GitLab URL: " + url);
    }

    /**
     * Load a document from GitLab URL
     */
    public Document loadFromUrl(String url, String accessToken, String username) {
        log.info("Loading GitLab content from URL: {}", url);
        
        GitLabUrlInfo urlInfo = parseGitLabUrl(url);
        log.info("Parsed GitLab URL: type={}, projectPath={}", urlInfo.contentType, urlInfo.projectPath);

        try {
            switch (urlInfo.contentType) {
                case "file":
                    return loadFile(urlInfo, accessToken, username);
                case "wiki":
                    return loadWikiPage(urlInfo, accessToken, username);
                case "merge_request":
                    return loadMergeRequestAsDocument(urlInfo, accessToken, username);
                case "commit":
                    return loadCommitAsDocument(urlInfo, accessToken, username);
                case "readme":
                default:
                    return loadReadme(urlInfo, accessToken, username);
            }
        } catch (Exception e) {
            log.error("Failed to load GitLab content: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to load GitLab content: " + e.getMessage(), e);
        }
    }

    /**
     * Load Merge Request as a Document for ingestion
     */
    private Document loadMergeRequestAsDocument(GitLabUrlInfo urlInfo, String accessToken, String username) throws IOException {
        log.info("Loading Merge Request: {} from project: {}", urlInfo.filePath, urlInfo.projectPath);
        
        // Reconstruct URL to reuse loadMergeRequest logic
        String mrUrl = String.format("%s/%s/-/merge_requests/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.filePath);
        
        Map<String, Object> mrData = loadMergeRequest(mrUrl, accessToken);
        
        String title = (String) mrData.get("title");
        String description = (String) mrData.get("description");
        String validChangedLines = (String) mrData.get("validChangedLines");
        
        StringBuilder content = new StringBuilder();
        content.append("# Merge Request: ").append(title).append("\n\n");
        content.append("## Description\n").append(description).append("\n\n");
        content.append("## Changes\n").append(validChangedLines);
        
        log.info("Successfully loaded MR: {} ({} chars)", title, content.length());
        
        Metadata metadata = new Metadata();
        // Use the MR URL as the source
        metadata.put("source", mrUrl);
        metadata.put("project_path", urlInfo.projectPath);
        metadata.put("mr_iid", urlInfo.filePath);
        metadata.put("title", title);
        metadata.put("content_type", "merge_request");
        if (username != null && !username.isEmpty()) {
            metadata.put("username", username);
        }
        
        return Document.from(content.toString(), metadata);
    }

    /**
     * Load Commit as a Document for ingestion
     */
    private Document loadCommitAsDocument(GitLabUrlInfo urlInfo, String accessToken, String username) throws IOException {
        log.info("Loading Commit: {} from project: {}", urlInfo.filePath, urlInfo.projectPath);
        
        // Reconstruct URL to reuse loadCommit logic
        String commitUrl = String.format("%s/%s/-/commit/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.filePath);
        
        Map<String, Object> commitData = loadCommit(commitUrl, accessToken);
        
        String sha = (String) commitData.get("sha");
        String title = (String) commitData.get("title");
        String message = (String) commitData.get("message");
        String validChangedLines = (String) commitData.get("validChangedLines");
        
        StringBuilder content = new StringBuilder();
        content.append("# Commit: ").append(sha.substring(0, 8)).append("\n\n");
        content.append("## Message\n").append(message).append("\n\n");
        content.append("## Changes\n").append(validChangedLines);
        
        log.info("Successfully loaded Commit: {} ({} chars)", sha.substring(0, 8), content.length());
        
        Metadata metadata = new Metadata();
        // Use the commit URL as the source
        metadata.put("source", commitUrl);
        metadata.put("project_path", urlInfo.projectPath);
        metadata.put("commit_sha", sha);
        metadata.put("title", title);
        metadata.put("content_type", "commit");
        if (username != null && !username.isEmpty()) {
            metadata.put("username", username);
        }
        
        return Document.from(content.toString(), metadata);
    }

    /**
     * Load README file from GitLab repository
     */
    private Document loadReadme(GitLabUrlInfo urlInfo, String accessToken, String username) throws IOException {
        log.info("Loading README from project: {}", urlInfo.projectPath);
        
        // URL-encode the project path (e.g., "namespace/project" -> "namespace%2Fproject")
        String encodedPath = urlInfo.projectPath.replace("/", "%2F");
        
        // Try different README variations
        String[] readmeNames = {"README.md", "README.MD", "README", "Readme.md", "readme.md"};
        
        for (String readmeName : readmeNames) {
            try {
                // GitLab API: GET /api/v4/projects/:id/repository/files/:file_path/raw
                String apiUrl = String.format("%s/api/v4/projects/%s/repository/files/%s/raw?ref=%s",
                    urlInfo.baseUrl, encodedPath, readmeName, urlInfo.branch != null ? urlInfo.branch : "main");
                
                log.info("Trying GitLab API: {}", apiUrl);
                
                String content = fetchContent(apiUrl, accessToken);
                
                if (content != null && !content.isEmpty()) {
                    log.info("Successfully loaded README: {} ({} chars)", readmeName, content.length());
                    
                    Metadata metadata = new Metadata();
                    // Use the repository URL as the source for the README
                    String repoUrl = String.format("%s/%s", urlInfo.baseUrl, urlInfo.projectPath);
                    metadata.put("source", repoUrl);
                    metadata.put("project_path", urlInfo.projectPath);
                    metadata.put("file_name", readmeName);
                    metadata.put("url", String.format("%s/%s", urlInfo.baseUrl, urlInfo.projectPath));
                    metadata.put("content_type", "readme");
                    if (username != null && !username.isEmpty()) {
                        metadata.put("username", username);
                    }
                    
                    return Document.from(content, metadata);
                }
            } catch (Exception e) {
                log.debug("README variant '{}' not found, trying next", readmeName);
            }
        }
        
        throw new IOException("README file not found in repository: " + urlInfo.projectPath);
    }

    /**
     * Load a specific file from GitLab repository
     */
    private Document loadFile(GitLabUrlInfo urlInfo, String accessToken, String username) throws IOException {
        log.info("Loading file: {} from project: {}", urlInfo.filePath, urlInfo.projectPath);
        
        String encodedPath = urlInfo.projectPath.replace("/", "%2F");
        String encodedFilePath = urlInfo.filePath.replace("/", "%2F");
        
        // GitLab API: GET /api/v4/projects/:id/repository/files/:file_path/raw
        String apiUrl = String.format("%s/api/v4/projects/%s/repository/files/%s/raw?ref=%s",
            urlInfo.baseUrl, encodedPath, encodedFilePath, urlInfo.branch != null ? urlInfo.branch : "main");
        
        log.info("Fetching file from GitLab API: {}", apiUrl);
        
        String content = fetchContent(apiUrl, accessToken);
        
        if (content == null || content.isEmpty()) {
            throw new IOException("File not found or empty: " + urlInfo.filePath);
        }
        
        log.info("Successfully loaded file: {} ({} chars)", urlInfo.filePath, content.length());
        
        Metadata metadata = new Metadata();
        // Use the file URL as the source
        String fileUrl = String.format("%s/%s/-/blob/%s/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.branch != null ? urlInfo.branch : "main", urlInfo.filePath);
        metadata.put("source", fileUrl);
        metadata.put("project_path", urlInfo.projectPath);
        metadata.put("file_path", urlInfo.filePath);
        metadata.put("file_name", urlInfo.filePath.substring(urlInfo.filePath.lastIndexOf('/') + 1));
        metadata.put("branch", urlInfo.branch);
        metadata.put("content_type", "file");
        if (username != null && !username.isEmpty()) {
            metadata.put("username", username);
        }
        
        return Document.from(content, metadata);
    }

    /**
     * Load a wiki page from GitLab
     */
    private Document loadWikiPage(GitLabUrlInfo urlInfo, String accessToken, String username) throws IOException {
        log.info("Loading wiki page: {} from project: {}", urlInfo.filePath, urlInfo.projectPath);
        
        String encodedPath = urlInfo.projectPath.replace("/", "%2F");
        String wikiSlug = urlInfo.filePath;
        
        // GitLab API: GET /api/v4/projects/:id/wikis/:slug
        String apiUrl = String.format("%s/api/v4/projects/%s/wikis/%s",
            urlInfo.baseUrl, encodedPath, wikiSlug);
        
        log.info("Fetching wiki from GitLab API: {}", apiUrl);
        
        String jsonResponse = fetchContent(apiUrl, accessToken);
        
        try {
            JsonNode wikiNode = objectMapper.readTree(jsonResponse);
            String content = wikiNode.get("content").asText();
            String title = wikiNode.get("title").asText();
            
            log.info("Successfully loaded wiki page: {} ({} chars)", title, content.length());
            
            Metadata metadata = new Metadata();
            // Use the wiki URL as the source
            String wikiUrl = String.format("%s/%s/-/wikis/%s", urlInfo.baseUrl, urlInfo.projectPath, wikiSlug);
            metadata.put("source", wikiUrl);
            metadata.put("project_path", urlInfo.projectPath);
            metadata.put("wiki_slug", wikiSlug);
            metadata.put("title", title);
            metadata.put("content_type", "wiki");
            if (username != null && !username.isEmpty()) {
                metadata.put("username", username);
            }
            
            return Document.from(content, metadata);
        } catch (Exception e) {
            throw new IOException("Failed to parse wiki response: " + e.getMessage(), e);
        }
    }

    /**
     * Fetch content from GitLab API
     */
    private String fetchContent(String apiUrl, String accessToken) throws IOException {
        RequestConfig requestConfig = RequestConfig.custom()
            .setConnectionRequestTimeout(Timeout.ofSeconds(30))
            .setResponseTimeout(Timeout.ofSeconds(30))
            .build();

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build()) {
            
            HttpGet request = new HttpGet(apiUrl);
            addAuthHeaders(request, accessToken);
            
            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();
                String responseBody = EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
                
                if (statusCode == 200) {
                    return responseBody;
                } else if (statusCode == 401 || statusCode == 403) {
                    throw new IOException("Authentication failed. Please check your GitLab access token. Status: " + statusCode);
                } else if (statusCode == 404) {
                    throw new IOException("Resource not found. Status: " + statusCode);
                } else {
                    throw new IOException("GitLab API returned status " + statusCode + ": " + responseBody);
                }
            } catch (org.apache.hc.core5.http.ParseException e) {
                throw new IOException("Failed to parse response: " + e.getMessage(), e);
            }
        }
    }

    /**
     * Get the source URL identifier for a given GitLab URL
     */
    public String getSourceUrl(String url) {
        GitLabUrlInfo urlInfo = parseGitLabUrl(url);
        switch (urlInfo.contentType) {
             case "file":
                 return String.format("%s/%s/-/blob/%s/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.branch != null ? urlInfo.branch : "main", urlInfo.filePath);
             case "wiki":
                 return String.format("%s/%s/-/wikis/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.filePath);
             case "merge_request":
                 return String.format("%s/%s/-/merge_requests/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.filePath);
             case "commit":
                 return String.format("%s/%s/-/commit/%s", urlInfo.baseUrl, urlInfo.projectPath, urlInfo.filePath);
             case "readme":
             default:
                 return String.format("%s/%s", urlInfo.baseUrl, urlInfo.projectPath);
        }
    }

    /**
     * Helper class to hold parsed GitLab URL information
     */
    private static class GitLabUrlInfo {
        String baseUrl;
        String projectPath;
        String contentType; // "readme", "file", "wiki"
        String filePath;
        String branch;

        GitLabUrlInfo(String baseUrl, String projectPath, String contentType, String filePath, String branch) {
            this.baseUrl = baseUrl;
            this.projectPath = projectPath;
            this.contentType = contentType;
            this.filePath = filePath;
            this.branch = branch;
        }
    }
    
    /**
     * Check if URL is a GitLab Merge Request URL
     */
    public boolean isMergeRequestUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        return GITLAB_MR_PATTERN.matcher(url).matches();
    }

    /**
     * Check if URL is a GitLab Commit URL
     */
    public boolean isCommitUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        return GITLAB_COMMIT_PATTERN.matcher(url).matches();
    }
    
    /**
     * Load Merge Request data from GitLab for code review
     * Returns a map containing MR metadata and code changes
     */
    public Map<String, Object> loadMergeRequest(String url, String accessToken) throws IOException {
        log.info("Loading GitLab Merge Request from URL: {}", url);
        
        Matcher mrMatcher = GITLAB_MR_PATTERN.matcher(url);
        if (!mrMatcher.matches()) {
            throw new IllegalArgumentException("Invalid GitLab Merge Request URL: " + url);
        }
        
        String baseUrl = "https://" + mrMatcher.group(1);
        String projectPath = mrMatcher.group(2);
        String mrIid = mrMatcher.group(3);
        
        log.info("Parsed MR URL: baseUrl={}, projectPath={}, mrIid={}", baseUrl, projectPath, mrIid);
        
        String encodedPath = projectPath.replace("/", "%2F");
        
        Map<String, Object> result = new HashMap<>();
        
        // Fetch MR details
        String mrApiUrl = String.format("%s/api/v4/projects/%s/merge_requests/%s",
            baseUrl, encodedPath, mrIid);
        log.info("Fetching MR details from: {}", mrApiUrl);
        
        String mrJson = fetchContent(mrApiUrl, accessToken);
        JsonNode mrNode = objectMapper.readTree(mrJson);
        
        result.put("title", mrNode.path("title").asText(""));
        result.put("description", mrNode.path("description").asText(""));
        result.put("author", mrNode.path("author").path("username").asText("unknown"));
        result.put("sourceBranch", mrNode.path("source_branch").asText(""));
        result.put("targetBranch", mrNode.path("target_branch").asText(""));
        result.put("state", mrNode.path("state").asText(""));
        result.put("webUrl", mrNode.path("web_url").asText(""));
        result.put("projectPath", projectPath);
        result.put("mrIid", mrIid);
        
        // Fetch MR changes/diffs
        String changesApiUrl = String.format("%s/api/v4/projects/%s/merge_requests/%s/changes",
            baseUrl, encodedPath, mrIid);
        log.info("Fetching MR changes from: {}", changesApiUrl);
        
        String changesJson = fetchContent(changesApiUrl, accessToken);
        JsonNode changesNode = objectMapper.readTree(changesJson);
        
        // Parse the changes into a formatted structure
        List<Map<String, Object>> changes = new ArrayList<>();
        StringBuilder validChangedLines = new StringBuilder();
        
        JsonNode changesArray = changesNode.path("changes");
        if (changesArray.isArray()) {
            for (JsonNode change : changesArray) {
                Map<String, Object> fileChange = new HashMap<>();
                String filePath = change.path("new_path").asText();
                fileChange.put("oldPath", change.path("old_path").asText(""));
                fileChange.put("newPath", filePath);
                fileChange.put("newFile", change.path("new_file").asBoolean(false));
                fileChange.put("deletedFile", change.path("deleted_file").asBoolean(false));
                fileChange.put("renamedFile", change.path("renamed_file").asBoolean(false));
                
                String diff = change.path("diff").asText("");
                fileChange.put("diff", diff);
                
                // Extract valid changed lines (additions only) for the review prompt
                extractValidChangedLines(filePath, diff, validChangedLines);
                
                changes.add(fileChange);
            }
        }
        
        result.put("changes", changes);
        result.put("validChangedLines", validChangedLines.toString());
        result.put("changesCount", changes.size());
        
        log.info("Successfully loaded MR #{} with {} file changes", mrIid, changes.size());
        
        return result;
    }

    /**
     * Load Commit data from GitLab for code review
     * Returns a map containing commit metadata and code changes
     */
    public Map<String, Object> loadCommit(String url, String accessToken) throws IOException {
        log.info("Loading GitLab Commit from URL: {}", url);
        
        Matcher commitMatcher = GITLAB_COMMIT_PATTERN.matcher(url);
        if (!commitMatcher.matches()) {
            throw new IllegalArgumentException("Invalid GitLab Commit URL: " + url);
        }
        
        String baseUrl = "https://" + commitMatcher.group(1);
        String projectPath = commitMatcher.group(2);
        String commitSha = commitMatcher.group(3);
        
        log.info("Parsed Commit URL: baseUrl={}, projectPath={}, commitSha={}", baseUrl, projectPath, commitSha);
        
        String encodedPath = projectPath.replace("/", "%2F");
        
        Map<String, Object> result = new HashMap<>();
        
        // Fetch commit details
        String commitApiUrl = String.format("%s/api/v4/projects/%s/repository/commits/%s",
            baseUrl, encodedPath, commitSha);
        log.info("Fetching commit details from: {}", commitApiUrl);
        
        String commitJson = fetchContent(commitApiUrl, accessToken);
        JsonNode commitNode = objectMapper.readTree(commitJson);
        
        String fullSha = commitNode.path("id").asText("");
        result.put("sha", fullSha);
        result.put("shortId", commitNode.path("short_id").asText(""));
        result.put("title", commitNode.path("title").asText(""));
        result.put("message", commitNode.path("message").asText(""));
        result.put("author", commitNode.path("author_name").asText("unknown"));
        result.put("authorEmail", commitNode.path("author_email").asText(""));
        result.put("committedDate", commitNode.path("committed_date").asText(""));
        result.put("webUrl", commitNode.path("web_url").asText(""));
        result.put("projectPath", projectPath);
        
        // Fetch commit diff
        String diffApiUrl = String.format("%s/api/v4/projects/%s/repository/commits/%s/diff",
            baseUrl, encodedPath, commitSha);
        log.info("Fetching commit diff from: {}", diffApiUrl);
        
        String diffJson = fetchContent(diffApiUrl, accessToken);
        JsonNode diffArray = objectMapper.readTree(diffJson);
        
        // Parse the diffs into a formatted structure
        List<Map<String, Object>> changes = new ArrayList<>();
        StringBuilder validChangedLines = new StringBuilder();
        
        if (diffArray.isArray()) {
            for (JsonNode diff : diffArray) {
                Map<String, Object> fileChange = new HashMap<>();
                String filePath = diff.path("new_path").asText();
                fileChange.put("oldPath", diff.path("old_path").asText(""));
                fileChange.put("newPath", filePath);
                fileChange.put("newFile", diff.path("new_file").asBoolean(false));
                fileChange.put("deletedFile", diff.path("deleted_file").asBoolean(false));
                fileChange.put("renamedFile", diff.path("renamed_file").asBoolean(false));
                
                String diffContent = diff.path("diff").asText("");
                fileChange.put("diff", diffContent);
                
                // Extract valid changed lines (additions only) for the review prompt
                extractValidChangedLines(filePath, diffContent, validChangedLines);
                
                changes.add(fileChange);
            }
        }
        
        result.put("changes", changes);
        result.put("validChangedLines", validChangedLines.toString());
        result.put("changesCount", changes.size());
        
        log.info("Successfully loaded commit {} with {} file changes", fullSha.substring(0, 8), changes.size());
        
        return result;
    }
    
    /**
     * Extract valid changed lines (additions) from a diff string
     * Format: filename:line -> code
     */
    private void extractValidChangedLines(String filePath, String diff, StringBuilder output) {
        if (diff == null || diff.isEmpty()) {
            return;
        }
        
        String[] lines = diff.split("\n");
        int currentLineNumber = 0;
        
        for (String line : lines) {
            // Parse hunk headers to get line numbers: @@ -old_start,old_count +new_start,new_count @@
            if (line.startsWith("@@")) {
                Pattern hunkPattern = Pattern.compile("@@\\s*-\\d+(?:,\\d+)?\\s*\\+(\\d+)(?:,\\d+)?\\s*@@");
                Matcher hunkMatcher = hunkPattern.matcher(line);
                if (hunkMatcher.find()) {
                    currentLineNumber = Integer.parseInt(hunkMatcher.group(1));
                }
                continue;
            }
            
            // Skip deleted lines (we only care about additions for review)
            if (line.startsWith("-")) {
                continue;
            }
            
            // Handle added lines
            if (line.startsWith("+") && !line.startsWith("+++")) {
                String codeLine = line.substring(1); // Remove the + prefix
                output.append(String.format("%s:%d -> %s\n", filePath, currentLineNumber, codeLine));
                currentLineNumber++;
            } else if (!line.startsWith("-") && !line.startsWith("\\")) {
                // Context lines (unchanged)
                currentLineNumber++;
            }
        }
    }

    /**
     * Post a comment to a GitLab Merge Request
     */
    public void postMergeRequestComment(String url, String accessToken, String commentBody) {
        log.info("Posting comment to MR: {}", url);
        
        Matcher matcher = GITLAB_MR_PATTERN.matcher(url);
        if (!matcher.find()) {
            throw new IllegalArgumentException("Invalid GitLab MR URL: " + url);
        }

        String baseUrl = "https://" + matcher.group(1);
        String projectPath = matcher.group(2);
        String mrIid = matcher.group(3);
        String encodedPath = projectPath.replace("/", "%2F");

        // API: POST /projects/:id/merge_requests/:merge_request_iid/notes
        String apiUrl = String.format("%s/api/v4/projects/%s/merge_requests/%s/notes",
            baseUrl, encodedPath, mrIid);

        RequestConfig requestConfig = RequestConfig.custom()
            .setConnectionRequestTimeout(Timeout.ofSeconds(30))
            .setResponseTimeout(Timeout.ofSeconds(30))
            .build();

        try (CloseableHttpClient httpClient = HttpClients.custom()
                .setDefaultRequestConfig(requestConfig)
                .build()) {

            HttpPost request = new HttpPost(apiUrl);
            addAuthHeaders(request, accessToken);
            request.setHeader("Content-Type", "application/json");

            // Format JSON body correctly
            String jsonBody = objectMapper.writeValueAsString(Map.of("body", commentBody));
            request.setEntity(new StringEntity(jsonBody, ContentType.APPLICATION_JSON));

            try (CloseableHttpResponse response = httpClient.execute(request)) {
                int statusCode = response.getCode();
                if (statusCode >= 200 && statusCode < 300) {
                    log.info("Successfully posted comment to GitLab MR");
                } else {
                    String errorBody = EntityUtils.toString(response.getEntity());
                    log.error("Failed to post comment. Status: {}, Body: {}", statusCode, errorBody);
                    // Do not throw exception to avoid breaking the async flow completely if comment fails
                }
            }
        } catch (Exception e) {
            log.error("Error posting comment to GitLab: {}", e.getMessage(), e);
        }
    }
}

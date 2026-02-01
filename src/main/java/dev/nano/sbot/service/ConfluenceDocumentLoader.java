package dev.nano.sbot.service;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.net.URIBuilder;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;

/**
 * Service for loading documents from Confluence using REST API.
 * Supports page content, attachments, and child pages with PAT authentication.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ConfluenceDocumentLoader {

	private static final Logger log = LoggerFactory.getLogger(ConfluenceDocumentLoader.class);
	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private CredentialService credentialService;

	@Value("${confluence.base-url}")
	private String configuredBaseUrl;

	@Value("${confluence.access-token:}")
	private String accessToken;

	@Value("${confluence.username}")
	private String username;

	@Value("${confluence.password}")
	private String password;

	// Default user ID for credential lookups (should match frontend default)
	private static final String DEFAULT_USER = "default-user";

	/**
	 * Resolve credential ID to actual token
	 */
	private String resolveToken(String providedToken) {
		log.info(">>> resolveToken() called with: {}...",
				providedToken != null && providedToken.length() > 5 ? providedToken.substring(0, 5) : "null/short");

		if (providedToken != null && providedToken.startsWith("credential:")) {
			String credentialId = providedToken.substring("credential:".length());
			log.info(">>> Extracted credential ID: {}", credentialId);

			try {
				var credentialOpt = credentialService.getCredentialById(DEFAULT_USER, credentialId);
				if (credentialOpt.isPresent()) {
					String decryptedToken = credentialService.getDecryptedToken(DEFAULT_USER, credentialId);
					log.info(">>> Successfully decrypted token: {}***",
							decryptedToken.substring(0, Math.min(10, decryptedToken.length())));
					return decryptedToken;
				} else {
					log.warn(">>> Credential NOT FOUND for ID: {}", credentialId);
					return null;
				}
			} catch (Exception e) {
				log.error(">>> EXCEPTION resolving credential: {}", credentialId, e);
				return null;
			}
		}

		// Handle case where token is just "credential" - try to find any Confluence
		// credential
		if (providedToken != null && providedToken.equalsIgnoreCase("credential")) {
			log.info(">>> Token is 'credential' keyword, looking for any Confluence credential");
			try {
				String decryptedToken = credentialService.getDecryptedTokenByProvider(DEFAULT_USER,
						dev.nano.sbot.model.CredentialProvider.CONFLUENCE);
				if (decryptedToken != null) {
					log.info(">>> Found Confluence credential, decrypted token: {}***",
							decryptedToken.substring(0, Math.min(10, decryptedToken.length())));
					return decryptedToken;
				} else {
					log.warn(">>> No Confluence credential found for default user");
					return null;
				}
			} catch (Exception e) {
				log.error(">>> EXCEPTION looking up Confluence credential", e);
				return null;
			}
		}

		log.info(">>> Token doesn't start with 'credential:', returning as-is");
		return providedToken;
	}

	/**
	 * Add authentication headers to HTTP request
	 */
	private void addAuthHeaders(HttpGet request, String providedToken, String username) {
		// Resolve credential ID if provided
		String resolvedToken = resolveToken(providedToken);

		// Trim the token to remove accidental whitespace
		if (resolvedToken != null) {
			resolvedToken = resolvedToken.trim();
		}

		log.info(">>> Using access token for authentication");

		// For Confluence Server/Data Center, PATs should be used with Bearer Auth
		if (resolvedToken != null && !resolvedToken.isEmpty()) {
			request.setHeader("Authorization", "Bearer " + resolvedToken);
			log.info(">>> Using Bearer token authentication");

			if (username != null && !username.trim().isEmpty()) {
				log.info(">>> (Username '{}' provided but using Bearer token)", username);
			}
		} else if (accessToken != null && !accessToken.trim().isEmpty()) {
			request.setHeader("Authorization", "Bearer " + accessToken);
			log.info(">>> Using configured access token from properties");
		} else {
			log.warn(">>> No access token provided - request may fail");
		}
	}

	/**
	 * Extract page ID from Confluence URL Supports formats: -
	 * https://domain.atlassian.net/wiki/spaces/SPACE/pages/123456789/Page+Title -
	 * https://domain.atlassian.net/wiki/pages/123456789 -
	 * https://domain.atlassian.net/display/SPACE/Page+Title?pageId=123456789 -
	 * https://domain.atlassian.net/display/SPACE/Page+Title (requires API call) -
	 * https://domain.com/pages/viewpage.action?spaceKey=SPACE&title=Page+Title
	 * (requires API call)
	 */
	public String extractPageIdFromUrl(String url) {
		if (url == null || url.trim().isEmpty()) {
			throw new IllegalArgumentException("URL cannot be null or empty");
		}

		// Pattern 1: /pages/123456789/
		Pattern pattern1 = Pattern.compile("/pages/(\\d+)");
		Matcher matcher1 = pattern1.matcher(url);
		if (matcher1.find()) {
			return matcher1.group(1);
		}

		// Pattern 2: ?pageId=123456789
		Pattern pattern2 = Pattern.compile("[?&]pageId=(\\d+)");
		Matcher matcher2 = pattern2.matcher(url);
		if (matcher2.find()) {
			return matcher2.group(1);
		}

		// Pattern 3: /display/SPACE/Page+Title - return null to indicate needs
		// resolution
		Pattern pattern3 = Pattern.compile("/display/([^/]+)/(.+)");
		Matcher matcher3 = pattern3.matcher(url);
		if (matcher3.find()) {
			return null; // Indicates this needs to be resolved via API
		}

		// Pattern 4: Check if viewpage.action URL has a pageId parameter
		if (url.contains("viewpage.action")) {
			Pattern pageIdInViewpage = Pattern.compile("[?&]pageId=(\\d+)");
			Matcher pageIdMatcher = pageIdInViewpage.matcher(url);
			if (pageIdMatcher.find()) {
				return pageIdMatcher.group(1);
			}
			// If no pageId in viewpage.action URL, return null to indicate needs resolution
			return null;
		}

		// Pattern 5: /pages/viewpage.action?spaceKey=SPACE&title=Title - return null to
		// indicate needs resolution
		Pattern pattern5 = Pattern.compile("/pages/viewpage\\.action\\?.*spaceKey=([^&]+).*title=([^&#]+)");
		Matcher matcher5 = pattern5.matcher(url);
		if (matcher5.find()) {
			return null; // Indicates this needs to be resolved via API
		}

		throw new IllegalArgumentException("Could not extract page ID from URL: " + url);
	}

	/**
	 * Extract space key and page title from /display/ URL or viewpage.action URL
	 */
	private String[] extractSpaceAndTitle(String url) {
		// Pattern for /display/SPACE/Page+Title
		Pattern displayPattern = Pattern.compile("/display/([^/]+)/([^?#]+)");
		Matcher displayMatcher = displayPattern.matcher(url);
		if (displayMatcher.find()) {
			String spaceKey = displayMatcher.group(1);
			String pageTitle = displayMatcher.group(2);
			// Don't decode here - keep the encoded format for API call
			return new String[] { spaceKey, pageTitle };
		}

		// Pattern for /pages/viewpage.action?spaceKey=SPACE&title=Title
		Pattern viewpagePattern = Pattern.compile("/pages/viewpage\\.action\\?.*spaceKey=([^&]+).*title=([^&#]+)");
		Matcher viewpageMatcher = viewpagePattern.matcher(url);
		if (viewpageMatcher.find()) {
			String spaceKey = viewpageMatcher.group(1);
			String pageTitle = viewpageMatcher.group(2);
			// Don't decode here - keep the encoded format for API call
			return new String[] { spaceKey, pageTitle };
		}

		return null;
	}

	/**
	 * Resolve page ID from space key and page title using Confluence API
	 */
	private String resolvePageId(
			String baseUrl,
			String accessToken,
			String username,
			String spaceKey,
			String pageTitle) throws IOException {

		String decodedTitle = decodeTitle(pageTitle);

		// Set explicit timeouts
		RequestConfig requestConfig = RequestConfig.custom().setConnectTimeout(Timeout.ofMilliseconds(200000))
				.setResponseTimeout(Timeout.ofMilliseconds(200000)).build();

		try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {

			// ========= Approach 0: Direct Content Lookup (Most Reliable) =========
			// GET /rest/api/content?title=...&spaceKey=...
			// This avoids CQL indexing lag and is the standard way to find a page by title
			URI directUri = new URIBuilder(baseUrl + "/rest/api/content")
					.addParameter("title", decodedTitle)
					.addParameter("spaceKey", spaceKey)
					.addParameter("limit", "1")
					.build();

			log.info("Trying direct content lookup: {}", directUri);
			String pageId = executeSearch(httpClient, directUri, accessToken, username, decodedTitle);
			if (pageId != null) {
				return pageId;
			}

			// ========= Approach 1: Exact title match in space (CQL) =========
			URI exactUri = new URIBuilder(baseUrl + "/rest/api/content/search")
					.addParameter(
							"cql",
							"space=\"" + spaceKey + "\" AND title=\"" + decodedTitle + "\"")
					.addParameter("limit", "1")
					.build();
			debugSpaceAccess(baseUrl, accessToken, username, spaceKey);

			log.debug("Trying exact title search: {}", exactUri);

			// ========= Approach 2: Fuzzy title search (global) =========
			URI fuzzyUri = new URIBuilder(baseUrl + "/rest/api/content/search")
					.addParameter("cql", "title~\"" + decodedTitle + "\"")
					.addParameter("limit", "5")
					.build();

			log.debug("Trying fuzzy title search: {}", fuzzyUri);

			pageId = executeSearch(httpClient, fuzzyUri, accessToken, username, decodedTitle);
			if (pageId != null) {
				return pageId;
			}

			// ========= Approach 3: Search by title only (ignore space) =========
			// Sometimes the space key in the URL is different from the internal space key
			URI globalUri = new URIBuilder(baseUrl + "/rest/api/content/search")
					.addParameter("cql", "title=\"" + decodedTitle + "\"")
					.addParameter("limit", "1")
					.build();

			log.debug("Trying global title search (ignoring space): {}", globalUri);
			pageId = executeSearch(httpClient, globalUri, accessToken, username, decodedTitle);
			if (pageId != null) {
				return pageId;
			}

			throw new IOException(
					"Page not found: '" + decodedTitle + "' in space '" + spaceKey + "'.");

		} catch (URISyntaxException e) {
			throw new IOException("Failed to build Confluence search URI", e);
		}
	}

	/**
	 * Diagnostic method to check if the user has access to the requested space.
	 * This helps differentiate between "Page doesn't exist" and "Permission
	 * denied".
	 */

	// Add to ConfluenceDocumentLoader.java after line 263 (after the first 404
	// error)

	private void debugSpaceAccess(String baseUrl, String accessToken, String username, String spaceKey) {
		log.info("========== DEBUGGING SPACE ACCESS ==========");
		log.info("Trying to access space with key: '{}'", spaceKey);

		try {
			String spacesUrl = baseUrl + "/rest/api/space?limit=100";
			HttpGet request = new HttpGet(spacesUrl);
			addAuthHeaders(request, accessToken, username);
			request.setHeader("Accept", "application/json");

			try (CloseableHttpClient httpClient = HttpClients.createDefault();
					CloseableHttpResponse response = httpClient.execute(request)) {

				int statusCode = response.getCode();
				String body = EntityUtils.toString(response.getEntity());

				log.info("List ALL spaces - HTTP Status: {}", statusCode);

				if (statusCode == 200) {
					JsonNode rootNode = objectMapper.readTree(body);
					JsonNode results = rootNode.get("results");

					if (results != null && results.isArray() && results.size() > 0) {
						log.info("========================================");
						log.info("YOU HAVE ACCESS TO {} SPACES:", results.size());
						log.info("========================================");

						for (JsonNode space : results) {
							String key = space.get("key").asText();
							String name = space.get("name").asText();
							log.info("Space Key: '{}' --> Space Name: '{}'", key, name);

							// Check if this might be the one we're looking for
							if (name.toLowerCase().contains("analytic") ||
									key.toLowerCase().contains("analytic")) {
								log.info("  ^^^ THIS MIGHT BE THE ONE YOU WANT! ^^^");
							}
						}
						log.info("========================================");
					} else {
						log.warn("You have access to 0 spaces - this is a permission problem!");
					}
				} else {
					log.error("Failed to list spaces - Status: {}, Response: {}", statusCode, body);
				}
			} catch (org.apache.hc.core5.http.ParseException e) {
				log.error("Parse error", e);
			}
		} catch (Exception e) {
			log.error("Exception listing spaces", e);
		}

		log.info("==========================================");
	}

	private String executeSearch(
			CloseableHttpClient httpClient,
			URI uri,
			String accessToken,
			String username,
			String expectedTitle) throws IOException {

		HttpGet request = new HttpGet(uri);
		addAuthHeaders(request, accessToken, username);
		request.setHeader("Accept", "application/json");

		try (CloseableHttpResponse response = httpClient.execute(request)) {
			String jsonResponse = EntityUtils.toString(response.getEntity());

			if (response.getCode() != 200) {
				log.error("Confluence search failed: HTTP {} - {}", response.getCode(), jsonResponse);
				return null;
			}

			JsonNode rootNode = objectMapper.readTree(jsonResponse);
			JsonNode results = rootNode.get("results");

			if (results == null || !results.isArray() || results.isEmpty()) {
				return null;
			}

			for (JsonNode result : results) {
				String resultTitle = result.get("title").asText();
				// If we are doing a fuzzy search (title~...), we should accept the first result
				// because Confluence search is usually good enough.
				// But we still prefer exact matches if possible.

				if (resultTitle.equalsIgnoreCase(expectedTitle)
						|| resultTitle.contains(expectedTitle)
						|| expectedTitle.contains(resultTitle)) {
					log.info("Resolved page: '{}' (ID: {})", resultTitle, result.get("id").asText());
					return result.get("id").asText();
				}
			}

			// If no "good" match found, but we have results, return the first one as a best
			// guess
			// This is risky but better than "Page not found" if the user is sure it exists.
			if (results.size() > 0) {
				JsonNode firstResult = results.get(0);
				String firstTitle = firstResult.get("title").asText();
				String firstId = firstResult.get("id").asText();
				log.warn("Exact title match failed, but returning first search result: '{}' (ID: {})", firstTitle,
						firstId);
				return firstId;
			}

			return null;
		} catch (org.apache.hc.core5.http.ParseException e) {
			throw new IOException("Failed to parse Confluence response", e);
		}
	}

	/**
	 * Extract base URL from Confluence page URL
	 */
	public String extractBaseUrl(String pageUrl) {
		if (pageUrl == null || pageUrl.trim().isEmpty()) {
			throw new IllegalArgumentException("URL cannot be null or empty");
		}

		// If URL already contains /wiki, keep it (Confluence Cloud API lives under
		// /wiki)
		Pattern patternWiki = Pattern.compile("(https?://[^/]+/wiki)");
		Matcher matcherWiki = patternWiki.matcher(pageUrl);
		if (matcherWiki.find()) {
			return matcherWiki.group(1);
		}

		// Otherwise, get the domain
		Pattern patternDomain = Pattern.compile("(https?://[^/]+)");
		Matcher matcherDomain = patternDomain.matcher(pageUrl);
		if (matcherDomain.find()) {
			String domain = matcherDomain.group(1);
			// Special-case Confluence Cloud: /display URLs should use /wiki/rest/api
			// Many cloud pages are shared as
			// https://<site>.atlassian.net/display/<space>/<title>
			// but the REST API must be called under
			// https://<site>.atlassian.net/wiki/rest/api
			if (domain.toLowerCase().endsWith(".atlassian.net") || domain.toLowerCase().contains("atlassian.net")) {
				return domain + "/wiki";
			}
			return domain;
		}

		throw new IllegalArgumentException("Could not extract base URL from: " + pageUrl);
	}

	/**
	 * Load a Confluence page directly from its URL
	 */
	public Document loadPageByUrl(String pageUrl, String accessToken, String username) throws IOException {
		log.info("========== CONFLUENCE DOCUMENT LOADER ==========");
		log.info("Input Parameters:");
		log.info("  - Page URL: {}", pageUrl);
		log.info("  - Access Token Length: {}", accessToken != null ? accessToken.length() : 0);
		log.info("  - Username: {}", username != null ? username : "null");
		log.info("Extracting base URL and page ID from: {}", pageUrl);

		String baseUrl = extractBaseUrl(pageUrl);
		log.info("  - Base URL: {}", baseUrl);

		String pageId = extractPageIdFromUrl(pageUrl);
		log.info("  - Page ID from URL: {}", pageId != null ? pageId : "Not found (needs resolution)");

		// If pageId is null, it means we have a /display/ URL without pageId parameter
		if (pageId == null) {
			log.info("Page ID not found in URL - attempting to resolve via API");
			String[] spaceAndTitle = extractSpaceAndTitle(pageUrl);
			if (spaceAndTitle != null) {
				String spaceKey = spaceAndTitle[0];
				String pageTitle = decodeTitle(spaceAndTitle[1]);
				log.info("  - Space Key: {}", spaceKey);
				log.info("  - Page Title: {}", pageTitle);
				log.info("Calling Confluence API to resolve page ID...");
				pageId = resolvePageId(baseUrl, accessToken, username, spaceKey, pageTitle);
				log.info("[SUCCESS] Successfully resolved page ID: {}", pageId);
			} else {
				log.error("[ERROR] Failed to extract space and title from URL");
				log.info("================================================");
				throw new IOException("Could not parse /display/ URL: " + pageUrl);
			}
		}

		log.info("Fetching page content from Confluence API...");
		Document doc = loadPageById(baseUrl, accessToken, username, pageId);
		log.info("[SUCCESS] Page loaded successfully. Content size: {} chars", doc.text().length());
		log.info("================================================");
		return doc;
	}

	/**
	 * Load a single Confluence page by ID
	 */
	public Document loadPageById(String baseUrl, String accessToken, String username, String pageId)
			throws IOException {
		String url = baseUrl + "/rest/api/content/" + pageId + "?expand=body.storage,version";
		log.info("========== LOADING PAGE BY ID ==========");
		log.info("API Endpoint: {}", url);
		log.info("Page ID: {}", pageId);
		log.info("Authentication Details:");
		log.info("  - Provided Token: {}",
				accessToken != null ? "Present (" + accessToken.length() + " chars)" : "Not provided");
		log.info("  - Configured Token: {}",
				this.accessToken != null && !this.accessToken.trim().isEmpty() ? "Present" : "Not configured");
		log.info("  - Username: {}", username != null ? username : "null");
		log.info("  - Configured Username: {}", this.username != null ? this.username : "null");

		// Set explicit timeouts (50 seconds connect, 50 seconds socket)
		RequestConfig requestConfig = RequestConfig.custom().setConnectTimeout(Timeout.ofMilliseconds(200000))
				.setResponseTimeout(Timeout.ofMilliseconds(200000)).build();

		try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {
			HttpGet request = new HttpGet(url);
			addAuthHeaders(request, accessToken, username);
			request.setHeader("Accept", "application/json");

			try (CloseableHttpResponse response = httpClient.execute(request)) {
				String jsonResponse = EntityUtils.toString(response.getEntity());
				int statusCode = response.getCode();

				log.info("HTTP Response: {}", statusCode);

				if (statusCode != 200) {
					log.error("========== CONFLUENCE API ERROR ==========");
					log.error("Failed to load page {}: HTTP {}", pageId, statusCode);
					log.error("Response body: {}",
							jsonResponse.length() > 1000 ? jsonResponse.substring(0, 1000) + "..." : jsonResponse);

					// Provide specific guidance based on status code
					String errorMessage;
					switch (statusCode) {
						case 401:
							errorMessage = "Authentication failed (401). Check your access token or credentials.";
							break;
						case 403:
							errorMessage = "Access forbidden (403). You don't have permission to view this page.";
							break;
						case 404:
							errorMessage = "Page not found (404). The page ID '" + pageId
									+ "' may not exist or may have been deleted.";
							break;
						default:
							errorMessage = "HTTP " + statusCode + ". Check server logs for details.";
					}

					log.error("Error Analysis: {}", errorMessage);
					log.error("========================================");
					throw new IOException("Failed to load Confluence page " + pageId + ": " + errorMessage);
				}

				JsonNode pageNode = objectMapper.readTree(jsonResponse);
				return parseConfluencePage(pageNode, baseUrl);
			} catch (org.apache.hc.core5.http.ParseException e) {
				throw new IOException("Failed to parse HTTP response", e);
			}
		}
	}

	/**
	 * Load all pages from a Confluence space
	 */
	public List<Document> loadPagesFromSpace(String baseUrl, String accessToken, String username, String spaceKey)
			throws IOException {
		List<Document> documents = new ArrayList<>();
		String url = baseUrl + "/rest/api/content?spaceKey=" + spaceKey + "&expand=body.storage,version&limit=100";

		try (CloseableHttpClient httpClient = HttpClients.createDefault()) {
			boolean hasMore = true;
			String nextUrl = url;

			while (hasMore) {
				HttpGet request = new HttpGet(nextUrl);
				addAuthHeaders(request, accessToken, username);
				request.setHeader("Accept", "application/json");

				try (CloseableHttpResponse response = httpClient.execute(request)) {
					String jsonResponse = EntityUtils.toString(response.getEntity());

					if (response.getCode() != 200) {
						log.error("Failed to load space {}: HTTP {}", spaceKey, response.getCode());
						throw new IOException("Failed to load Confluence space: " + response.getCode());
					}

					JsonNode rootNode = objectMapper.readTree(jsonResponse);
					JsonNode results = rootNode.get("results");

					if (results != null && results.isArray()) {
						for (JsonNode pageNode : results) {
							try {
								Document doc = parseConfluencePage(pageNode, baseUrl);
								documents.add(doc);
							} catch (Exception e) {
								log.warn("Failed to parse page, skipping: {}", e.getMessage());
							}
						}
					}

					// Check for pagination
					JsonNode links = rootNode.get("_links");
					if (links != null && links.has("next")) {
						nextUrl = baseUrl + links.get("next").asText();
					} else {
						hasMore = false;
					}
				} catch (org.apache.hc.core5.http.ParseException e) {
					throw new IOException("Failed to parse HTTP response", e);
				}
			}
		}

		log.info("Loaded {} documents from Confluence space: {}", documents.size(), spaceKey);
		return documents;
	}

	/**
	 * Search for pages in Confluence using CQL
	 * Returns a list of pages with basic info (id, title, url)
	 */
	public List<Document> searchPages(String baseUrl, String accessToken, String username, String cql, int limit)
			throws IOException {
		List<Document> documents = new ArrayList<>();
		String url;
		try {
			url = new URIBuilder(baseUrl + "/rest/api/content/search")
					.addParameter("cql", cql)
					.addParameter("limit", String.valueOf(limit))
					.build().toString();
		} catch (URISyntaxException e) {
			throw new IOException("Failed to build Confluence search URI", e);
		}

		log.info("Searching Confluence with CQL: {}", cql);
		log.info("Search URL: {}", url);

		// Set explicit timeouts
		RequestConfig requestConfig = RequestConfig.custom()
				.setConnectTimeout(Timeout.ofMilliseconds(200000))
				.setResponseTimeout(Timeout.ofMilliseconds(200000))
				.build();

		try (CloseableHttpClient httpClient = HttpClients.custom().setDefaultRequestConfig(requestConfig).build()) {
			HttpGet request = new HttpGet(url);
			addAuthHeaders(request, accessToken, username);
			request.setHeader("Accept", "application/json");

			try (CloseableHttpResponse response = httpClient.execute(request)) {
				String jsonResponse = EntityUtils.toString(response.getEntity());
				int statusCode = response.getCode();

				if (statusCode != 200) {
					log.error("Confluence search failed: HTTP {} - {}", statusCode, jsonResponse);
					return documents;
				}

				JsonNode rootNode = objectMapper.readTree(jsonResponse);
				JsonNode results = rootNode.get("results");

				if (results != null && results.isArray()) {
					for (JsonNode pageNode : results) {
						try {
							// For search results, we skip full body load to be fast
							// but we provide metadata for the URL
							Document doc = parseConfluencePageMinimal(pageNode, baseUrl);
							documents.add(doc);
						} catch (Exception e) {
							log.warn("Failed to parse search result, skipping: {}", e.getMessage());
						}
					}
				}
			} catch (org.apache.hc.core5.http.ParseException e) {
				throw new IOException("Failed to parse HTTP response", e);
			}
		}

		log.info("Found {} search results from Confluence", documents.size());
		return documents;
	}

	/**
	 * Minimal parser for search results (avoids heavy body load)
	 */
	private Document parseConfluencePageMinimal(JsonNode pageNode, String baseUrl) {
		String id = pageNode.get("id").asText();
		String title = pageNode.get("title").asText();

		String webui = pageNode.has("_links") && pageNode.get("_links").has("webui")
				? pageNode.get("_links").get("webui").asText()
				: "/pages/" + id;
		String pageUrl = baseUrl + webui;

		Metadata metadata = new Metadata();
		metadata.put("source", pageUrl);
		metadata.put("page_id", id);
		metadata.put("title", title);
		metadata.put("url", pageUrl);

		// Minimal text for search results
		String text = "Title: " + title + "\nURL: " + pageUrl;
		return Document.from(text, metadata);
	}

	/**
	 * Parse a Confluence page JSON node into a Document
	 */
	private Document parseConfluencePage(JsonNode pageNode, String baseUrl) {
		String id = pageNode.get("id").asText();
		String title = pageNode.get("title").asText();
		String type = pageNode.get("type").asText();

		// Extract body content (HTML format)
		String content = "";
		JsonNode bodyNode = pageNode.get("body");
		if (bodyNode != null && bodyNode.has("storage")) {
			content = bodyNode.get("storage").get("value").asText();
			// Strip HTML tags for cleaner text
			content = stripHtmlTags(content);
		}

		// Extract version info
		String version = "1";
		if (pageNode.has("version")) {
			version = pageNode.get("version").get("number").asText();
		}

		// Build page URL
		String webui = pageNode.has("_links") && pageNode.get("_links").has("webui")
				? pageNode.get("_links").get("webui").asText()
				: "/pages/" + id;
		String pageUrl = baseUrl + webui;

		// Create metadata
		Metadata metadata = new Metadata();
		metadata.put("source", pageUrl); // Use page URL as source for deletion support
		metadata.put("page_id", id);
		metadata.put("title", title);
		metadata.put("type", type);
		metadata.put("version", version);
		metadata.put("url", pageUrl);

		// Combine title and content for better context
		String fullText = "Title: " + title + "\n\n" + content;

		log.debug("Loaded Confluence page: {} (ID: {})", title, id);
		return Document.from(fullText, metadata);
	}

	/**
	 * Simple HTML tag stripper
	 */
	private String stripHtmlTags(String html) {
		if (html == null) {
			return "";
		}

		// Remove HTML tags
		String text = html.replaceAll("<[^>]+>", " ");

		// Replace common HTML entities
		text = text.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
				.replace("&quot;", "\"").replace("&#39;", "'");

		// Clean up multiple spaces and newlines
		text = text.replaceAll("\\s+", " ").trim();

		return text;
	}

	private String decodeTitle(String encodedTitle) {
		try {
			String normalized = encodedTitle.replace("+", " ");
			return URLDecoder.decode(normalized, StandardCharsets.UTF_8);
		} catch (Exception e) {
			return encodedTitle;
		}
	}

}

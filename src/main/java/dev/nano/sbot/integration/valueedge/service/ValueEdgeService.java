package dev.nano.sbot.integration.valueedge.service;

import dev.nano.sbot.integration.valueedge.model.ValueEdgeTicket;

import java.util.Optional;

/**
 * Service interface for interacting with OpenText Value Edge / ALM Octane.
 * Provides ticket management, search, and defect tracking capabilities.
 * 
 * @author vvarakavi
 * @since 1.0
 */
public interface ValueEdgeService {
    
    /**
     * Checks if a URL is a valid Value Edge ticket URL.
     * @param url The URL to check.
     * @return true if the URL matches Value Edge patterns.
     */
    boolean isValueEdgeUrl(String url);

    /**
     * Extracts the Ticket ID from a Value Edge URL.
     * @param url The URL to parse.
     * @return The ticket ID if found, empty otherwise.
     */
    Optional<String> extractTicketId(String url);

    /**
     * Extracts all referenced Ticket IDs from a text block.
     * Example: "Issue 12345" -> ["12345"]
     * @param text The text to scan.
     * @return List of extracted ticket IDs.
     */
    java.util.List<String> extractTicketIdsFromText(String text);

    /**
     * Extracts Ticket IDs from Value Edge URLs found within a text block.
     * Example: "Check https://valedge/entity/12345" -> ["12345"]
     * @param text The text to scan.
     * @return List of extracted ticket IDs.
     */
    java.util.List<String> extractTicketIdsFromUrls(String text);

    /**
     * Fetches a ticket from Value Edge by ID.
     * @param ticketId The ID of the ticket.
     * @return The ticket details.
     */
    ValueEdgeTicket getTicket(String ticketId);

    /**
     * Fetches a ticket from Value Edge by URL.
     * @param url The URL of the ticket.
     * @return The ticket details.
     */
    ValueEdgeTicket getTicketByUrl(String url);

    /**
     * Posts a comment to a Value Edge ticket.
     * @param ticketId The ID of the ticket.
     * @param comment The comment text to post.
     */
    void postComment(String ticketId, String comment);

    /**
     * Searches ValueEdge for work items matching the given keywords.
     * Searches across defects, user stories, and features.
     * @param keywords The search keywords (can be pipe-separated for multiple terms).
     * @return List of matching tickets with their details.
     */
    java.util.List<ValueEdgeTicket> searchWorkItems(String keywords);

    /**
     * Searches ValueEdge for work items matching the given keywords with a limit.
     * @param keywords The search keywords (can be pipe-separated for multiple terms).
     * @param maxResults Maximum number of results to return.
     * @return List of matching tickets with their details.
     */
    java.util.List<ValueEdgeTicket> searchWorkItems(String keywords, int maxResults);

    /**
     * Searches ValueEdge for work items related to a specific error from logs.
     * Uses error-specific extraction and ranking strategies:
     * - Prioritizes exception class names (e.g., NullPointerException)
     * - Extracts class names from stack traces
     * - Recognizes error codes (ERR-123, HTTP 500)
     * - Ranks results by error similarity
     * 
     * @param errorLog The error log content to search for.
     * @param maxResults Maximum number of results to return.
     * @return List of matching tickets ranked by relevance to the error.
     */
    java.util.List<ValueEdgeTicket> searchWorkItemsByError(String errorLog, int maxResults);
}

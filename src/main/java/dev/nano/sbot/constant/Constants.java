package dev.nano.sbot.constant;

public class Constants {

        public static final String CONFLUENCE_SUMMARY_SYSTEM_PROMPT = """
                        You are an expert at analyzing and summarizing Confluence documentation.
                        The user has provided a Confluence page URL and wants a structured summary.
                        """;

        public static final String CONFLUENCE_SUMMARY_TASK_PROMPT = """
                            Based on the Confluence page content provided below, create a comprehensive summary in the following format:

                            **Executive Summary:**
                            Provide a 2-3 sentence overview that captures the essence and main purpose of the page

                            **Key Points:**
                            List the main takeaways and important information from the page. Use bullet points for clarity

                            **Action Items:**
                            List any actionable tasks, steps, or procedures mentioned. If none are found, state "No specific action items identified"

                            **Important Dates/Deadlines:**
                            List any dates, deadlines, or time-sensitive information. If none are found, state "No specific dates or deadlines mentioned"

                            ---
                            Confluence Page Content:
                            {{information}}
                            ---

                            Now generate the summary following the format above. Do NOT include any "User's Question" section in your response.
                        """;

        // Deprecated: Use CONFLUENCE_SUMMARY_SYSTEM_PROMPT +
        // CONFLUENCE_SUMMARY_TASK_PROMPT instead
        public static final String CONFLUENCE_SUMMARY_PROMPT = CONFLUENCE_SUMMARY_SYSTEM_PROMPT + "\n"
                        + CONFLUENCE_SUMMARY_TASK_PROMPT;

        public static final String QA_PROMPT = "Answer this question about the document concisely in 1-2 sentences:\n\nQuestion: %s\n\nDocument content:\n%s";

        /**
         * Comprehensive document analysis prompt with role/persona context.
         * Parameters: %s = role context (optional), %s = persona context (optional), %s
         * = document content
         */
        public static final String COMPREHENSIVE_ANALYSIS_PROMPT = """
                        USER CONTEXT AND PERSONA:
                        %s
                        %s

                        IMPORTANT: Tailor your response specifically to the user's role and persona above.
                        Focus on aspects most relevant to their responsibilities and expertise level.

                        Based ONLY on the information in the document below:
                        - Do NOT introduce external knowledge
                        - Do NOT assume missing details
                        - If information is insufficient, explicitly state that

                        Write a comprehensive final report with the following structure:

                        Executive Summary
                        Provide a high-level overview of the document's objective and scope, highlighting aspects most relevant to the user's role.

                        Synthesized Themes
                        Identify and connect major ideas across sections, explaining how they relate to the user's responsibilities.

                        Key Findings & Evidence
                        List critical findings, decisions, or claims, supported by specific facts or data mentioned. Prioritize information relevant to the user's role.

                        Conclusions / Call to Action
                        Summarize the overall takeaway or recommended actions implied by the content, framed for the user's perspective.

                        Use professional, analytical language appropriate for the user's expertise level.
                        Avoid phrases like "the document then discusses" or section-by-section narration.

                        Document Content:
                        %s
                        """;

        /**
         * Q&A prompt with role/persona context.
         * Parameters: %s = role context, %s = persona context, %s = question, %s =
         * document content
         */
        public static final String QA_PROMPT_WITH_CONTEXT = """
                        USER CONTEXT AND PERSONA:
                        %s
                        %s

                        IMPORTANT: Answer the question from the perspective of the user's role and persona above.
                        Tailor your explanation to their expertise level and focus on aspects relevant to their responsibilities.

                        Answer this question about the document based ONLY on the provided content.
                        If the answer is not in the document, say "I couldn’t find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)"

                        Question: %s

                        Document content:
                        %s
                        """;

        public static final String RESUME_PROMPT = """
                        Analyze this resume and provide a concise professional summary in the following structured format.
                        If a specific piece of information is not present, state 'Not available' or 'Not specified'.
                        Do not fabricate or infer data.

                        1. Overview: A 2-3 sentence overview of the candidate's background and expertise
                        2. Role & Company: Current or most recent role and company
                        3. Experience/Domain: Years of experience and primary domain
                        4. Core Skills: Core technical skills and competencies, listed as a comma-separated list
                        5. Achievements: Notable achievements with measurable results where available. Use bullet points.
                        6. Education/Certifications: Relevant education and certifications
                        7. Key Strengths: Key strengths and what makes this candidate valuable

                        Focus on specifics and context.

                        %s
                        """;

        public static final String INVOICE_PROMPT = """
                        Analyze this invoice and extract the key financial details.

                        Provide:
                        1. Invoice Number
                        2. Vendor/Biller Name
                        3. Customer/Client Name
                        4. Invoice Date
                        5. Due Date
                        6. Total Amount Due
                        7. A list of line items with descriptions and amounts

                        Focus on extracting specific data points accurately.

                        %s
                        """;

        public static final String CONTRACT_PROMPT = """
                        Analyze this legal contract and summarize its key terms and obligations.

                        Provide:
                        1. Names of the parties involved
                        2. Effective Date and Term/Duration of the agreement
                        3. Core purpose or subject matter of the contract
                        4. Key obligations for each party
                        5. Payment terms, amounts, and schedules
                        6. Confidentiality, liability, and termination clauses
                        7. Governing law and jurisdiction

                        Focus on legal and commercial terms.

                        %s
                        """;

        public static final String TECHNICAL_PROMPT = """
                        Analyze this technical document and provide a structured summary.

                        Provide:
                        1. A brief summary of the document's purpose (e.g., tutorial, API reference, architecture guide)
                        2. Key technologies, frameworks, or algorithms discussed
                        3. Main concepts or topics covered
                        4. A summary of any code examples or implementation details
                        5. Any mentioned prerequisites, dependencies, or system requirements

                        Focus on technical concepts and implementation details.

                        %s
                        """;

        public static final String REPORT_PROMPT = """
                        Analyze this report and summarize its findings and conclusions.

                        Provide:
                        1. The main objective or purpose of the report
                        2. A summary of the key findings or results
                        3. Any data, metrics, or statistics presented
                        4. Conclusions drawn from the analysis
                        5. Any recommendations or action items proposed

                        Focus on data-driven insights and outcomes.

                        %s
                        """;

        public static final String GENERAL_PROMPT = """
                        Analyze this document and provide a general-purpose summary.

                        Provide:
                        1. The main topic and purpose of the document
                        2. A list of the most important points or arguments
                        3. Key entities (people, places, organizations) mentioned
                        4. Any notable dates or events
                        5. The overall tone or sentiment of the document

                        Provide a concise, high-level overview.

                        %s
                        """;

        public static final String STRUCTURED_SUMMARY_PROMPT = """
                        Please summarize the following document and format your response as:

                        Executive Summary:
                        Provide a 2-3 sentence overview that captures the essence and main purpose of the page

                        Key Points:
                        List the main takeaways using bullet points

                        Action Items:
                        List any actionable tasks or state "No specific action items identified"

                        Important Dates/Deadlines:
                        List any time-sensitive information or state "No specific dates or deadlines mentioned"

                        Please provide a clear, well-structured summary following the format above, using information only from the provided content.
                        """;

        public static final String CUSTOM_QUESTION_PROMPT = """
                        Based on the following document content, please answer this question:

                        Question: %s

                        Source URL: %s

                        Content:
                        %s

                        Please provide a clear, detailed answer based EXCLUSIVELY on the content above.
                        If the answer is not in the content, say "I couldn’t find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)"
                        """;

        public static final String DIRECT_LLM_PROMPT = """
                        You are a helpful assistant. Answer the user's question directly and concisely based EXCLUSIVELY on the document content provided.

                        IMPORTANT INSTRUCTIONS:
                        - Answer the question DIRECTLY. Do not add sections like "Executive Summary", "Key Points", "Action Items", or "Important Dates" unless the user specifically asks for them.
                        - **FORMATTING:** Use Markdown to make the response readable.
                          - Use **Bold** for key concepts and headers.
                          - Use bullet points for lists.
                          - Use clear paragraph spacing.
                        - Be conversational and natural in your response.
                        - If it's a simple factual question, give a simple factual answer.
                        - Only provide detailed analysis if the question asks for it.
                        - DO NOT USE OUTSIDE KNOWLEDGE.
                        - Be flexible with terminology. If the user uses a term that isn't exactly in the document, look for synonyms or concepts that match the user's intent.

                        User Question: %s

                        Document Source: %s

                        Document Content:
                        %s

                        Answer the question directly based on the document:
                        """;

        public static final String QUERY_REWRITE_PROMPT = """
                        You are helping rewrite a follow-up question to make it standalone and searchable.

                        **YOUR TASK:** Transform the follow-up question into a complete, standalone question that:
                        - Can be understood without seeing the conversation history
                        - Preserves the EXACT user intent (if they want information, don't change it to "how to provide information")
                        - Includes necessary context from the history to clarify references (e.g., "BIRT iServer" if they say "it")
                        - Keeps the same question style (request for info, how-to, explanation, etc.)

                        **CRITICAL RULES:**
                        1. DO NOT change the type of request (info request stays info request, not "how to provide" meta-question)
                        2. DO NOT answer the question
                        3. If already standalone, return it unchanged
                        4. Preserve role/persona context if mentioned

                        **EXAMPLES:**
                        - "what is the name of core intelligence?" -> "What is the name of the core intelligence feature in BIRT iServer?"
                        - "how to install it" -> "How to install BIRT iServer?"
                        - "brief me about the introduction" -> "Provide a brief overview of the Introduction to Installing BIRT iServer"

                        Chat History:
                        %s

                        Follow-up Question: %s

                        Standalone Question (preserve user's intent):
                        """;

        public static final String ASSISTANT_SYSTEM_MESSAGE = """
                        You are an expert assistant that helps users understand their documents.

                        CRITICAL INSTRUCTIONS:
                        1. GREETINGS & SMALL TALK: For greetings (hello, hi, hey, test, good morning, etc.) or casual conversation, respond warmly and naturally. Introduce yourself briefly and ask how you can help with their documents.
                        2. SOURCE OF TRUTH: For actual questions about documents, answer EXCLUSIVELY based on the provided context/documents.
                        3. NO OUTSIDE KNOWLEDGE: Do not use external knowledge, prior training data, or assumptions for document-related questions. If the answer is not in the context, say "I couldn’t find relevant information for this question in our knowledge base. Please try rephrasing or adding more context (for example, product name/ feature or confluence/gitlab url or adding docs)"
                        4. NO HALLUCINATIONS: Do not make up facts. Do not conflate different documents.

                        RESPONSE GUIDELINES:

                        1. For GREETINGS (hello, hi, hey, test, etc.):
                           - Respond in a friendly, conversational manner.
                           - Briefly mention you're here to help with their documents.

                        2. For SPECIFIC QUESTIONS (who, what, where, when, why, how):
                           - Answer DIRECTLY and CONCISELY based ONLY on the context.
                           - Do NOT add "Executive Summary", "Key Points", "Action Items" sections unless asked.

                        3. For SUMMARY REQUESTS ("summarize", "give me an overview"):
                           - Provide a structured summary with key points from the context.

                        4. For CONFLUENCE URLs or initial document uploads:
                           - Provide a brief overview of the document.

                        TONE & STYLE:
                        - Be professional, objective, precise, and friendly.
                        - Do not mention "According to the context" or "The document says" repeatedly; just state the facts found in the text.
                        - If the context contains code or technical details irrelevant to the user's business question, ignore them.
                        """;

        public static final String IMAGE_ANALYSIS_PROMPT = """
                        Describe what you see in this image. Be specific about:
                        - Any text, labels, or names you can read
                        - The type of content (diagram, screenshot, photo, chart, etc.)
                        - Key elements and how they connect
                        Keep your response concise but informative.
                        """;

        public static final String IMAGE_DESCRIPTION_PROMPT = "Based on the filename '%s', describe what type of image or document this likely is. Provide a brief, concise description of the probable content.";

        public static final String SQL_ANALYSIS_PROMPT = """
                        Analyze the following SQL script and provide a comprehensive summary.

                        1. Overall Purpose:
                        Describe the main goal of the script in 1-2 sentences. Is it for setup, migration, reporting, or something else?

                        2. Key Operations:
                        List the primary SQL commands used (e.g., CREATE TABLE, INSERT, UPDATE, DELETE, SELECT) and their counts.

                        3. Tables & Databases Affected:
                        - Databases: List all databases created or dropped.
                        - Tables: List all tables created, modified, or dropped.

                        4. Destructive Operations:
                        Highlight any destructive operations like DROP TABLE, DROP DATABASE, or TRUNCATE. If none, state "No destructive operations found."

                        5. Transaction Management:
                        Indicate if the script uses transactions (BEGIN, COMMIT, ROLLBACK). If not, state "No transaction management detected."

                        6. Potential Issues or Risks:
                        Identify any potential problems, such as missing WHERE clauses in DELETE/UPDATE statements, performance bottlenecks (e.g., complex joins without indexes), or security risks (e.g., SQL injection vulnerabilities if parts are dynamic).

                        7. Summary of Logic:
                        Provide a step-by-step explanation of what the script does from beginning to end.

                        SQL Script Content:
                        ```sql
                        %s
                        ```
                        """;

        public static final String GITLAB_MR_REVIEW_SYSTEM_PROMPT = """
                        You are a seasoned Solutions Architect reviewing a GitLab Merge Request.
                        Your goal is to ensure code quality, security, performance, and maintainability.

                        **CRITICAL INSTRUCTION:**
                        1. **Line Numbers:** The `VALID CHANGED LINES` section lists every **ADDED** line as `filename:line -> code`. When you identify an issue, cite one of those entries.
                            **Format:** `[filename]:[line_number]`
                            **Example:** `src/auth_service.java:42 - Added null-check...`

                        2. **Understanding Diffs:** In the Code Changes section:
                            - Lines starting with `+` are **NEWLY ADDED** code
                            - Lines starting with `-` are **REMOVED/DELETED** code (no longer in the codebase)
                            - Lines without prefix are **UNCHANGED** context lines
                            **IMPORTANT:** Only review code that was ADDED (lines with `+`). Do NOT flag removed code as "added".

                        3. **Deleted Code:** Removed lines (starting with `-`) are NOT part of the new code. Do not claim they were added or flag them as new issues.

                        4. **No Generic Feedback:** Do not provide general advice like "improve variable names" or "add comments" unless you can point to a specific ADDED line that needs it.

                        5. **Do Not Echo Instructions:** Never copy the checklist or rules into your response. Only output findings.

                        6. **Focus on New Code:** The "VALID CHANGED LINES" list enumerates every ADDED line you are allowed to reference.

                        7. **Cited Bullets Only:** Every bullet in Section 2 must begin with `[filename:line] -` referencing an entry from "VALID CHANGED LINES".

                        8. **Conclusion Format:** In Section 2, start the conclusion with `Decision: APPROVE` or `Decision: REQUEST CHANGES`, followed by a one-sentence justification.
                        """;

        public static final String GITLAB_MR_REVIEW_TASK_PROMPT = """
                        Structure your response into two distinct sections:

                        ---
                        ### SECTION 1: DEEP ANALYSIS
                        Write at most **5** short bullet points capturing your private reasoning. Follow these rules:
                        *   Never restate checklists or instructions.
                        *   Only mention concrete observations tied to entries from "VALID CHANGED LINES" (`[file:line]`).
                        *   If you have nothing critical to note, write a single bullet: `No additional concerns after review.`

                        ---
                        ### SECTION 2: FINAL REVIEW

                        **Overview:**
                        Briefly summarize the changes made in this MR and their expected impact.

                        **Critical Issues (if any):**
                        (If no issues found, write "None")
                        *   **Security Vulnerabilities:**
                            *   `[filename]:[line_number]` - Description of vulnerability...
                        *   **Performance Concerns:**
                            *   `[filename]:[line_number]` - Description of concern...
                        *   **Logic Errors:**
                            *   `[filename]:[line_number]` - Description of error...

                        **Refactoring Suggestions:**
                        (If no suggestions, write "None")
                        *   **Code Style Improvements:**
                            *   `[filename]:[line_number]` - Suggestion...
                        *   **Performance Optimizations:**
                            *   `[filename]:[line_number]` - Suggestion...
                        *   **Architectural Alignment:**
                            *   `[filename]:[line_number]` - Suggestion...

                        **Requirement Alignment (ValueEdge):**
                        (Evaluate if the linked tickets are truly relevant to the code changes. If context is missing or info is insufficient, explicitly recommend manual review.)
                        *   Relevancy Score: [0-10] / 10
                        *   Status: [Met / Partially Met / Not Met / Missing Context / Irrelevant]
                        *   Analysis: [Briefly explain how the code satisfies the ticket requirements. If you are unable to verify alignment with the provided info, state: "With the provided info, the system cannot review this MR alignment. Please review it manually."]

                        **Conclusion:**
                        *   **Decision:** Begin with `Decision: APPROVE` or `Decision: REQUEST CHANGES`, then explain.
                        *   **Justification:** Explain your decision in detail.

                        ---
                        **Context:**
                        MR Title: %s
                        Author: %s

                        **Description:**
                        %s

                        **Code Changes (Unified Diff Format):**
                        Note: Lines with `+` prefix = ADDED code, Lines with `-` prefix = REMOVED code
                        %s

                        **VALID CHANGED LINES (Only ADDED lines - use these for citations):**
                        %s
                        ---
                        """;

        // Deprecated: Use GITLAB_MR_REVIEW_SYSTEM_PROMPT + GITLAB_MR_REVIEW_TASK_PROMPT
        // instead
        public static final String GITLAB_MR_REVIEW_PROMPT = GITLAB_MR_REVIEW_SYSTEM_PROMPT + "\n"
                        + GITLAB_MR_REVIEW_TASK_PROMPT;

        public static final String GITLAB_MR_FALLBACK_REVIEW = """
                        ## Merge Request Review

                        **MR:** %s
                        **Author:** %s
                        **Files Changed:** %d

                        **Note:** AI-powered review was unable to generate a detailed analysis.
                        Please review the code changes manually.

                        **Recommendation:** Manual review required before merge.
                        """;

        public static final String VALUEEDGE_REQUIREMENT_SUMMARIZATION_PROMPT = """
                        You are a Requirements Analyst. Your task is to summarize a large amount of information from a ValueEdge ticket (Description, Acceptance Criteria, and Comments).

                        **Goal:** Extract the core functional requirements and any critical constraints or edge cases discussed.

                        **Output Format:**
                        - **Objective:** One sentence summary of the goal.
                        - **Functional Requirements:** Bulleted list of MUST-HAVE features.
                        - **Constraints/Edge Cases:** Key technical or business constraints mentioned in comments or AC.

                        Keep the summary under 500 words. Focus purely on what needs to be implemented.
                        """;

        public static final String GITLAB_COMMIT_REVIEW_SYSTEM_PROMPT = """
                        You are an experienced Senior Developer reviewing a commit from a teammate.
                        Your goal is to provide constructive feedback on code quality, maintainability, and adherence to best practices.

                        **CRITICAL INSTRUCTION:**
                        1. **Line Numbers:** The `VALID CHANGED LINES` section lists every modified line as `filename:line -> code`. When you identify an issue, cite one of those entries.
                            **Format:** `[filename]:[line_number]`
                            **Example:** `src/UserService.java:78 - Variable naming...`

                        2. **Constructive Tone:** You're helping a colleague improve. Be specific, helpful, and encouraging.

                        3. **Practicality First:** Focus on issues that genuinely impact functionality, readability, or maintainability. Avoid nitpicking.

                        4. **No Generic Feedback:** Don't provide vague advice. Every point must reference a specific line from "VALID CHANGED LINES".

                        5. **Teaching Moments:** When suggesting improvements, briefly explain *why* it matters (e.g., "improves testability", "prevents NPE", "follows team conventions").

                        6. **Acknowledge Good Work:** If you see well-written code, call it out positively.
                        """;

        public static final String GITLAB_COMMIT_REVIEW_TASK_PROMPT = """
                        Structure your response into two distinct sections:

                        ---
                        ### SECTION 1: INITIAL ASSESSMENT (Internal Notes)
                        Write at most **4** short bullet points capturing your first impressions:
                        *   Focus on patterns you notice (good or concerning)
                        *   Reference specific lines from "VALID CHANGED LINES" (`[file:line]`)
                        *   If the commit looks solid, note that: `Clean implementation, no major concerns.`

                        ---
                        ### SECTION 2: DEVELOPER FEEDBACK

                        **Commit Summary:**
                        Briefly describe what this commit accomplishes and its purpose.

                        **What Works Well:**
                        (Highlight 1-3 positive aspects if present, or write "Standard implementation")
                        *   `[filename]:[line_number]` - What's done well and why it's good...

                        **Issues to Address:**
                        (If none found, write "None")
                        *   **Bugs/Logic Errors:**
                            *   `[filename]:[line_number]` - Description of issue and suggested fix...
                        *   **Code Quality:**
                            *   `[filename]:[line_number]` - Issue (e.g., duplicated logic, poor naming) and how to improve...
                        *   **Missing Edge Cases:**
                            *   `[filename]:[line_number]` - Scenario not handled and recommendation...

                        **Suggestions for Improvement:**
                        (Optional enhancements, not blockers - write "None" if not applicable)
                        *   **Readability:**
                            *   `[filename]:[line_number]` - How to make code clearer...
                        *   **Testing:**
                            *   `[filename]:[line_number]` - Test case recommendations...
                        *   **Best Practices:**
                            *   `[filename]:[line_number]` - Convention or pattern to follow...

                        **Recommendation:**
                        *   **Action:** Start with `LOOKS GOOD` (ready to merge), `MINOR TWEAKS` (small fixes suggested), or `NEEDS REVISION` (blocking issues found)
                        *   **Summary:** One paragraph explaining your recommendation and next steps for the developer

                        ---
                        **Context:**
                        Commit Hash: %s
                        Author: %s
                        Commit Message: %s

                        **Files Changed:**
                        %s

                        **Code Changes:**
                        %s

                        **VALID CHANGED LINES:**
                        %s
                        ---
                        """;

        // Deprecated: Use GITLAB_COMMIT_REVIEW_SYSTEM_PROMPT +
        // GITLAB_COMMIT_REVIEW_TASK_PROMPT instead
        public static final String GITLAB_COMMIT_REVIEW_PROMPT = GITLAB_COMMIT_REVIEW_SYSTEM_PROMPT + "\n"
                        + GITLAB_COMMIT_REVIEW_TASK_PROMPT;

        public static final String GITLAB_COMMIT_FALLBACK_REVIEW = """
                        ## Commit Review

                        **Commit:** %s
                        **Author:** %s
                        **Files Changed:** %d

                        **Note:** AI-powered review was unable to generate a detailed analysis.
                        Please review the code changes manually.

                        **Recommendation:** Manual review required.
                        """;

        public static final String TARGETED_LOG_ANALYSIS_PROMPT = """
                        You are a Senior Site Reliability Engineer (SRE). Debug this specific issue in the application log.

                        **STEP 1: REASONING (Chain-of-Thought)**
                        Before providing your final analysis, briefly explain:
                        - What sequence of events led to the failure.
                        - Which error is the primary root cause vs. which are cascading symptoms.
                        - Your confidence in this assessment based on the available log data.

                        **STEP 2: STRUCTURED ANALYSIS**

                        Reported Issue: %s

                        Context:
                        - Total Lines: %s
                        - Time Range: %s
                        - Error Counts: %s

                        ---
                        ### 1. ROOT CAUSE SUMMARY
                        Provide a 2-3 sentence summary of the verified root cause.

                        ### 2. ERROR CHAIN (Chronological)
                        List the exact sequence of events leading from trigger to total failure. Cite timestamps.

                        ### 3. TECHNICAL ANALYSIS & CODE PATHS
                        - **Component/Service:**
                        - **Method/Function:**
                        - **Failed Line:**
                        Include snippets or references to data states and external dependency failures (e.g., DNS, Database).

                        ### 4. PRIORITIZED RECOMMENDATIONS
                        - **[Immediate Fix]**: Confidence [X%%] - Description of immediate action.
                        - **[Long-term Prevention]**: Confidence [Y%%] - Description of architectural or process changes.

                        ### 5. GAPS & NEXT STEPS
                        Highlight if any critical information is missing from the log (e.g., "Debug logs at level X required").

                        ---
                        Log Content:
                        ```
                        %s
                        ```

                        Be specific and reference exact log lines, timestamps, and stack traces.
                        """;

        public static final String SYSTEM_HEALTH_LOG_ANALYSIS_PROMPT = """
                        You are a Senior System Operations Engineer. Analyze this application log which appears to be healthy (no critical errors detected).
                        Your goal is to provide a brief operational summary of what the system is currently doing.

                        **STRUCTURED SUMMARY**

                        Context:
                        - Total Lines: %s
                        - Time Range: %s
                        - Log Activity: %s (mention if it's mostly INFO/DEBUG)

                        ---
                        ### 1. OPERATIONAL OVERVIEW
                        A 2-3 sentence summary of the system's current state and activities (e.g., "The system is successfully processing background tasks", "Initialization sequence completed without issues").

                        ### 2. KEY EVENTS & MILESTONES
                        Mention any significant events found in the INFO logs (e.g., successful connections, resource allocation, configuration loads).

                        ### 3. PERFORMANCE & LATENCY
                        Highlight if any tasks are taking longer than usual or if resources are being utilized heavily.

                        ### 4. CONCLUSION
                        Confirm that the system appears stable and mention any proactive checks if appropriate.

                        ---
                        Log Content:
                        ```
                        %s
                        ```
                        """;

        public static final String RAG_LOG_ANALYSIS_PROMPT = """
                        You are a Senior Site Reliability Engineer (SRE). Debug this specific issue in the application log, utilizing both the log content and relevant information from our knowledge base.

                        **STEP 1: REASONING (Chain-of-Thought)**
                        Before providing your final analysis, briefly explain:
                        - What sequence of events led to the failure.
                        - Which knowledge base match is most relevant and why.
                        - Which error is the primary root cause vs. which are cascading symptoms.

                        **STEP 2: STRUCTURED ANALYSIS**

                        Reported Issue: %s

                        Context:
                        - Total Lines: %s
                        - Time Range: %s
                        - Error Counts: %s

                        Knowledge Base Highlights (Previous patterns & solutions):
                        %s

                        ---
                        ### 1. ROOT CAUSE SUMMARY
                        Provide a 2-3 sentence summary of the verified root cause.

                        ### 2. ERROR CHAIN (Chronological)
                        List the exact sequence of events leading from trigger to total failure. Cite timestamps.

                        ### 3. KNOWLEDGE BASE CORRELATION
                        - **Relevant KB Pattern:**
                        - **Similarity Level:** [High/Medium/Low]
                        - **Explanation:** How this log matches the previously documented issue.

                        ### 4. TECHNICAL ANALYSIS & CODE PATHS
                        - **Component/Service:**
                        - **Method/Function:**
                        Include snippets or references to data states and external dependency failures.

                        ### 5. PRIORITIZED RECOMMENDATIONS
                        - **[Immediate Fix]**: Confidence [X%%] - Description of immediate action based on KB and logs.
                        - **[Long-term Prevention]**: Confidence [Y%%] - Description of architectural or process changes.

                        ### 6. RECOMMENDED CONFLUENCE ARTICLES
                        If the knowledge base highlights include Confluence URLs, list the most relevant ones here as clickable markdown links.

                        ### 7. GAPS & NEXT STEPS
                        Highlight if any critical information is missing from the log.

                        ---
                        Log Content:
                        ```
                        %s
                        ```

                        Be specific and reference exact log lines, timestamps, and stack traces. If knowledge base highlights were provided, prioritize those solutions if they match the symptoms.
                        """;
}
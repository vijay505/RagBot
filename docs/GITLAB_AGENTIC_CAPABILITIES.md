# GitLab Agentic Capabilities Roadmap

To transform the current `GitLabManagementService` (which is primarily read-heavy/RAG-focused) into a fully "Agentic" service, we need to introduce **write capabilities**, **autonomous decision-making**, and **event-driven workflows**.

Here are the key areas for expansion:

## 1. Interactive Issue Management
Currently, the system likely reads issues. An agent should be able to manage the lifecycle of issues.

*   **Auto-Triage:** Analyze new issues, label them (e.g., "bug", "enhancement"), and assign them to the correct developer based on `git blame` or expertise.
*   **Conversational Creation:** User says "Report a bug about the login timeout", Agent asks clarifying questions and POSTs a formatted issue to GitLab.
*   **Duplicate Detection:** Before creating a new issue, search existing vectors/embeddings to check if a similar issue exists.

**New Actions:**
*   `createIssue(projectId, title, description, labels, assigneeId)`
*   `commentOnIssue(projectId, issueId, comment)`
*   `updateIssueStatus(projectId, issueId, state_event)` (close/reopen)

## 2. Active Merge Request (MR) Agent
Instead of just summarizing MRs, the agent can actively participate in the review loop.

*   **Inline Code Review:** Instead of a general summary, post specific comments on lines of code using the `POST /projects/:id/merge_requests/:merge_request_iid/discussions` API.
*   **Policy Enforcement:** Check for requirements (e.g., "No `System.out.println`", "Test coverage must be > 80%") and vote/approval status.
*   **Auto-Merge:** If all checks pass and the review is positive, the agent can trigger the merge.

**New Actions:**
*   `postMergeRequestComment(projectId, mrId, body)`
*   `approveMergeRequest(projectId, mrId)`
*   `mergeMergeRequest(projectId, mrId)`

## 3. Pipeline "Doctor" (CI/CD Analysis)
Pipelines define the heartbeat of the repo. An agent can monitor and fix them.

*   **Failure Analysis:** When a pipeline fails, fetch the trace log of the failed job. Feed the error log into the LLM to diagnose the root cause.
*   **Auto-Fix Suggestions:** If the error is simple (e.g., "missing dependency"), suggest the `pom.xml` or `package.json` change.
*   **Retry Flaky Jobs:** If the analysis suggests a transient issue (network timeout), the agent can trigger a retry.

**New Actions:**
*   `getPipelineJobs(projectId, pipelineId)`
*   `getJobTrace(projectId, jobId)`
*   `retryJob(projectId, jobId)`

## 4. Code & Repository Mutation
The ultimate agentic behavior is writing code.

*   **Feature Scaffolding:** "Create a new Spring Boot controller for UserProfile". The agent generates code and commits it to a new feature branch.
*   **Refactoring:** "Rename this class and update all references."
*   **Release Management:** "Prepare release v1.2.0". The agent updates version numbers, creates a tag, and generates release notes.

**New Actions:**
*   `createBranch(projectId, branchName, ref)`
*   `createCommit(projectId, branch, commitMessage, actions[])` (supports create, delete, move, update files)

## 5. Architectural Recommendations

### A. Separate Read vs. Write
Keep `GitLabDocumentLoader` for reading/loading. Create a `GitLabActionService` for Side Effects (Writes).

### B. Tool Definitions
If using an Agent framework (like LangChain's `Tool` annotation), define these methods as tools so the LLM knows it *can* perform these actions.

```java
@Tool("Create a new issue in the GitLab project")
public String createIssue(@P("Title of the issue") String title, @P("Description") String desc) {
    // calling GitLab API...
}
```

### C. Webhooks (Event Driven)
Instead of polling, expose a Controller endpoint `/api/webhooks/gitlab` to receive push/issue/mr events. This triggers the agent proactively.

## Example Implementation Step: Add PUT/POST Support

Modify `GitLabDocumentLoader` to support authenticated write operations.

```java
public void postComment(String projectId, String issueId, String body, String token) {
    String url = String.format("https://gitlab.com/api/v4/projects/%s/issues/%s/notes", projectId, issueId);
    HttpPost request = new HttpPost(url);
    request.setEntity(new StringEntity(objectMapper.writeValueAsString(Map.of("body", body))));
    // ... execute
}
```

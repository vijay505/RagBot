package dev.nano.sbot.model;

/**
 * Supported external service providers for credential storage.
 */
public enum CredentialProvider {
    CONFLUENCE("Confluence", "Atlassian Confluence wiki pages"),
    VALUEEDGE("ValueEdge", "OpenText ValueEdge ALM"),
    GITHUB("GitHub", "GitHub repositories"),
    GITLAB("GitLab", "GitLab repositories"),
    BITBUCKET("Bitbucket", "Bitbucket repositories"),
    JIRA("Jira", "Atlassian Jira issue tracking"),
    AZURE_DEVOPS("Azure DevOps", "Microsoft Azure DevOps services"),
    GENERIC("Generic", "Generic API token");

    private final String displayName;
    private final String description;

    CredentialProvider(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}

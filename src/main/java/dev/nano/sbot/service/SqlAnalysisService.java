package dev.nano.sbot.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import dev.nano.sbot.constant.Constants;

/**
 * Service for analyzing SQL scripts using AI-powered and heuristic methods.
 * Extracts schema information, detects patterns, and identifies potential issues.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class SqlAnalysisService {

	// Use centralized in-house AI service
	private final CentralizedAIService aiService;

	public SqlAnalysisService(CentralizedAIService aiService) {
		this.aiService = aiService;
	}

	/**
	 * Enhanced SQL Script Analysis
	 * Supports both AI-powered analysis (when available) and robust fallback heuristics.
	 */
	public void analyzeSql(String content, String[] lines, List<String> keyPoints, 
	                        List<String> errors, Map<String, Object> meta) {

	    // Prepare uppercase version once for performance
	    String upperContent = content.toUpperCase(Locale.ROOT);

	    // Step 1: Try AI analysis first (rich semantic understanding)
	    if (useAI()) {
	        String prompt = buildSqlPrompt(content);
	        if (analyzeWithAI(prompt, keyPoints, errors, meta)) {
	            meta.put("analysisEngine", "AI");
            return; // AI succeeded - we're done
	        }
	        // If AI fails or is unavailable, fall through to heuristic analysis
	    }

	    // Step 2: Fallback to comprehensive rule-based analysis
	    analyzeSqlFallback(content, lines, upperContent, keyPoints, errors, meta);
	    meta.put("analysisEngine", "Heuristic/Fallback");
	}

	/**
	 * Builds the prompt for the AI service to analyze the SQL script.
	 */
	private String buildSqlPrompt(String content) {
		// Truncate if content is excessively long to avoid hitting token limits
		String truncatedContent = content.length() > 12000 ? content.substring(0, 12000) : content;
		return String.format(Constants.SQL_ANALYSIS_PROMPT, truncatedContent);
	}

	/**
	 * Comprehensive fallback analysis using heuristics
	 */
	private void analyzeSqlFallback(String content, String[] lines, String upperContent,
	                                List<String> keyPoints, List<String> errors, Map<String, Object> meta) {

	    Map<String, Integer> statementCounts = new HashMap<>();
	    Set<String> tables = new LinkedHashSet<>(); // preserve order, avoid duplicates
	    Set<String> databases = new LinkedHashSet<>();
	    boolean hasTransaction = false;
	    boolean hasStoredProc = false;
	    boolean hasDestructive = false;

	    for (String line : lines) {
	        String trimmed = line.trim();
	        if (trimmed.isEmpty() || trimmed.startsWith("--") || trimmed.startsWith("#") || 
	            trimmed.startsWith("/*") || trimmed.startsWith("//")) {
	            continue; // skip comments and empty lines
	        }

	        String upper = trimmed.toUpperCase(Locale.ROOT);

	        // Count statements and extract names
	        if (upper.startsWith("SELECT")) {
	            statementCounts.merge("SELECT", 1, Integer::sum);
	        } else if (upper.startsWith("INSERT INTO")) {
	            statementCounts.merge("INSERT", 1, Integer::sum);
	            extractTableName(upper, "INSERT INTO", tables);
	        } else if (upper.startsWith("UPDATE")) {
	            statementCounts.merge("UPDATE", 1, Integer::sum);
	            extractTableName(upper, "UPDATE", tables);
	        } else if (upper.startsWith("DELETE FROM")) {
	            statementCounts.merge("DELETE", 1, Integer::sum);
	            extractTableName(upper, "DELETE FROM", tables);
	        } else if (upper.startsWith("CREATE TABLE")) {
	            statementCounts.merge("CREATE TABLE", 1, Integer::sum);
	            extractTableName(upper, "CREATE TABLE", tables);
	        } else if (upper.startsWith("CREATE DATABASE")) {
	            statementCounts.merge("CREATE DATABASE", 1, Integer::sum);
	            extractDatabaseName(upper, databases);
	        } else if (upper.startsWith("CREATE INDEX") || upper.startsWith("CREATE UNIQUE INDEX")) {
	            statementCounts.merge("CREATE INDEX", 1, Integer::sum);
	        } else if (upper.startsWith("ALTER TABLE")) {
	            statementCounts.merge("ALTER TABLE", 1, Integer::sum);
	            extractTableName(upper, "ALTER TABLE", tables);
	        } else if (upper.startsWith("DROP TABLE")) {
	            statementCounts.merge("DROP TABLE", 1, Integer::sum);
	            hasDestructive = true;
	            extractTableName(upper, "DROP TABLE", tables);
	        } else if (upper.startsWith("DROP DATABASE")) {
	            statementCounts.merge("DROP DATABASE", 1, Integer::sum);
	            hasDestructive = true;
	        } else if (upper.startsWith("TRUNCATE TABLE")) {
	            statementCounts.merge("TRUNCATE", 1, Integer::sum);
	            hasDestructive = true;
	        } else if (upper.contains("CREATE PROCEDURE") || upper.contains("CREATE FUNCTION") ||
	                   upper.contains("CREATE OR REPLACE PROCEDURE") || upper.contains("CREATE OR REPLACE FUNCTION")) {
	            hasStoredProc = true;
	        }

	        // Transaction detection
	        if (upper.matches(".*\\b(BEGIN|START|CATEGORY|COMMIT|ROLLBACK)\\b.*")) {
	            hasTransaction = true;
	        }
	    }

	    // Database system detection
	    String dbSystem = detectDatabaseSystem(upperContent);
	    keyPoints.add("Database System: " + dbSystem);

	    // Script type determination
	    String scriptType = determineScriptType(statementCounts, hasStoredProc);
	    keyPoints.add("Script Type: " + scriptType);

	    // Statement summary
	    int totalStatements = statementCounts.values().stream().mapToInt(Integer::intValue).sum();
	    keyPoints.add("Total Statements: " + totalStatements);

	    if (!statementCounts.isEmpty()) {
	        String breakdown = statementCounts.entrySet().stream()
	                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
	                .map(e -> e.getKey() + " (" + e.getValue() + ")")
	                .collect(Collectors.joining(", "));
	        keyPoints.add("Statement Breakdown: " + breakdown);
	    }

	    // Tables and databases
	    if (!tables.isEmpty()) {
	        String tableList = String.join(", ", tables.stream().limit(12).toList());
	        keyPoints.add("Tables Affected: " + tableList + (tables.size() > 12 ? " (and more)" : ""));
	    }
	    if (!databases.isEmpty()) {
	        keyPoints.add("Databases: " + String.join(", ", databases));
	    }

	    // Features
	    if (hasTransaction) keyPoints.add("Uses Transaction Control: YES");
	    if (hasStoredProc) keyPoints.add("Contains Stored Procedures/Functions: YES");

	    // Risk & issue detection
	    if (hasDestructive) {
        keyPoints.add("[WARNING] Contains Destructive Operations (DROP/TRUNCATE)");
    }

	    detectSqlIssues(content, upperContent, errors);

	    // Metadata
	    meta.put("statementCount", totalStatements);
	    meta.put("statementTypes", new HashMap<>(statementCounts));
	    meta.put("tablesAffected", new ArrayList<>(tables));
	    meta.put("databases", new ArrayList<>(databases));
	    meta.put("hasTransaction", hasTransaction);
	    meta.put("hasDestructive", hasDestructive);
	    meta.put("hasStoredProcedures", hasStoredProc);
	    meta.put("databaseSystem", dbSystem);
	}

	/** Improved issue detection with fewer false positives */
	private void detectSqlIssues(String content, String upperContent, List<String> errors) {
	    // Dangerous DELETE/UPDATE without WHERE
	    if (upperContent.contains("DELETE FROM") && 
	        !upperContent.matches(".*DELETE\\s+FROM\\s+[^;]+\\bWHERE\\b.*")) {
	        errors.add("HIGH RISK: DELETE statement without WHERE clause - will delete ALL rows!");
	    }
	    if (upperContent.contains("UPDATE ") && 
	        upperContent.contains("SET ") && 
	        !upperContent.matches(".*UPDATE\\s+[^;]+\\bWHERE\\b.*")) {
	        errors.add("HIGH RISK: UPDATE statement without WHERE clause - will modify ALL rows!");
	    }

	    // Dynamic SQL risks
	    if (content.contains("EXEC(") || content.contains("sp_execute") || content.contains("EXECUTE(")) {
	        errors.add("Potential SQL Injection Risk: Dynamic SQL execution detected (EXEC/EXECUTE)");
	    }

	    // Transaction recommendation
	    if ((upperContent.contains("DELETE") || upperContent.contains("UPDATE") || 
	         upperContent.contains("INSERT") || upperContent.contains("DROP") || 
	         upperContent.contains("TRUNCATE")) &&
	        !upperContent.matches(".*\\b(BEGIN|START)\\s+TRANSACTION.*")) {
	        errors.add("RECOMMENDATION: Consider wrapping data-modifying operations in a transaction");
	    }
	}

	/** Robust table name extraction */
	private void extractTableName(String upperStatement, String keyword, Set<String> tables) {
	    try {
	        int start = upperStatement.indexOf(keyword) + keyword.length();
	        String remaining = upperStatement.substring(start).trim();

	        // Skip optional clauses like IF EXISTS, IF NOT EXISTS
	        if (remaining.startsWith("IF EXISTS")) {
	            remaining = remaining.substring(9).trim();
	        } else if (remaining.startsWith("IF NOT EXISTS")) {
	            remaining = remaining.substring(13).trim();
	        }

	        // Take first identifier (may include schema: schema.table)
	        String candidate = remaining.split("\\s+")[0]
	                .replaceAll("[`\"'\\[]", "")  // remove quotes/brackets
	                .replaceAll("[^A-Z0-9_\\.]", ""); // keep only alphanum, underscore, dot

	        if (!candidate.isEmpty() && !candidate.equals("IF")) {
	            tables.add(candidate);
	        }
	    } catch (Exception ignored) {}
	}

	/** Database name extraction */
	private void extractDatabaseName(String upperStatement, Set<String> databases) {
	    try {
	        String remaining = upperStatement.substring(upperStatement.indexOf("CREATE DATABASE") + 15).trim();
	        if (remaining.startsWith("IF NOT EXISTS")) {
	            remaining = remaining.substring(13).trim();
	        }
	        String name = remaining.split("\\s+")[0]
	                .replaceAll("[`\"']", "")
	                .replaceAll("[^A-Z0-9_]", "");
	        if (!name.isEmpty()) {
	            databases.add(name);
	        }
	    } catch (Exception ignored) {}
	}

	/** Database system detection (expanded and refined) */
	private String detectDatabaseSystem(String upperContent) {
	    if (upperContent.contains("AUTO_INCREMENT") || upperContent.contains("ENGINE=INNODB") || 
	        upperContent.contains("BACKTICKS")) return "MySQL / MariaDB";
	    if (upperContent.contains("SERIAL") || upperContent.contains("RETURNING") || 
	        upperContent.contains("NEXTVAL(")) return "PostgreSQL";
	    if (upperContent.contains("IDENTITY(") || upperContent.contains("GETDATE()") || 
	        upperContent.contains("[DBO]")) return "Microsoft SQL Server";
	    if (upperContent.contains("DUAL") || upperContent.contains("ROWNUM") || 
	        upperContent.contains("NVL(")) return "Oracle Database";
	    if (upperContent.contains("AUTOINCREMENT") || upperContent.contains("PRAGMA")) return "SQLite";
	    return "Generic / Unknown SQL Dialect";
	}

	/** Smart script type classification */
	private String determineScriptType(Map<String, Integer> counts, boolean hasStoredProc) {
	    if (hasStoredProc) return "Stored Procedures / Functions";
	    if (counts.containsKey("DROP TABLE") || counts.containsKey("DROP DATABASE")) return "Cleanup / Teardown Script";
	    if (counts.containsKey("CREATE TABLE") && counts.getOrDefault("CREATE TABLE", 0) >= 2) return "Database Schema Creation";
	    if (counts.containsKey("ALTER TABLE")) return "Schema Migration / Evolution Script";
	    if (counts.getOrDefault("INSERT", 0) > 5) return "Data Seeding / Import Script";
	    if (counts.containsKey("SELECT") && counts.size() == 1) return "Query / Reporting Script";
	    if (counts.containsKey("UPDATE") || counts.containsKey("DELETE")) return "Data Modification (DML) Script";
	    return "Mixed / General SQL Script";
	}

	// ==================== AI Analysis Methods ====================

	private boolean useAI() {
		return aiService != null && aiService.isAvailable();
	}

	private boolean analyzeWithAI(String prompt, List<String> keyPoints, 
	                              List<String> errors, Map<String, Object> meta) {
		try {
			String analysis = aiService.analyze(prompt);
			
			if (analysis != null && !analysis.isEmpty()) {
				keyPoints.add(analysis);
				meta.put("aiAnalysis", analysis);
				meta.put("ai_summary", analysis); // Required for DocumentAnalysisService to use as summary
				meta.put("aiAnalyzed", true);
				return true;
			}
		} catch (Exception e) {
			// Fall back to rule-based
		}
		return false;
	}
}
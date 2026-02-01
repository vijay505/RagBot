package dev.nano.sbot.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import dev.nano.sbot.constant.Constants;
import dev.nano.sbot.service.DocumentTypeDetector.DocumentType;

/**
 * Service for analyzing PDF documents including text extraction, OCR, and AI analysis.
 * Supports password-protected PDFs and image-based content via Tesseract OCR.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class PdfAnalysisService {
	
	private static final Logger log = LoggerFactory.getLogger(PdfAnalysisService.class);

	// Use centralized in-house AI service instead of Anthropic API
	private final CentralizedAIService aiService;
	private final ImageAnalysisService imageAnalysisService;
	private DocumentTypeDetector docTypeDetector;

	public PdfAnalysisService(CentralizedAIService aiService, DocumentTypeDetector docTypeDetector, 
			ImageAnalysisService imageAnalysisService) {
		this.aiService = aiService;
		this.docTypeDetector = docTypeDetector;
		this.imageAnalysisService = imageAnalysisService;
	}

	private static final Pattern PHONE_PATTERN = Pattern.compile("\\b\\d{10}\\b|\\b\\d{3}[-.]?\\d{3}[-.]?\\d{4}\\b");
	private static final Pattern DATE_PATTERN = Pattern.compile("\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b");
	private static final Pattern AMOUNT_PATTERN = Pattern.compile("\\$\\s?[\\d,]+\\.?\\d*");
	private static final Pattern URL_PATTERN = Pattern.compile("https?://[\\w.-]+(?:/[\\w._-]*)*");
	
	// Minimum text length to consider PDF as text-based (not image-based)
	private static final int MIN_TEXT_LENGTH = 100;

	/**
	 * Main analysis method - your original signature preserved
	 * 
	 * Performance Note: For PDFs with mixed content (text + images), we prioritize speed.
	 * Vision AI is ONLY used for purely image-based PDFs (< 100 chars extracted).
	 * If a 300-page PDF has 200 pages of text, text extraction will succeed and Vision AI won't run.
	 */
	public void analyzePdf(MultipartFile file, List<String> keyPoints, List<String> errors, Map<String, Object> meta, String password)
			throws Exception {
		log.info("========== PDF ANALYSIS SERVICE ==========");
		log.info("Loading PDF document...");
		boolean passwordProvided = password != null && !password.isBlank();
		
		// Read file bytes so we can reload if needed for OCR fallback
		byte[] pdfBytes = file.getBytes();
		
		try (PDDocument doc = passwordProvided ? 
				PDDocument.load(new ByteArrayInputStream(pdfBytes), password) : 
				PDDocument.load(new ByteArrayInputStream(pdfBytes))) {
			int pageCount = doc.getNumberOfPages();
			meta.put("pages", pageCount);
			log.info("  - Pages: {}", pageCount);

			log.info("Extracting text content from PDF...");
			PDFTextStripper stripper = new PDFTextStripper();
			stripper.setSortByPosition(true);
			String text = stripper.getText(doc);
			log.info("  - Extracted {} chars of text", text.length());

			String[] lines = text.split("\r?\n");
			log.info("  - {} lines of text", lines.length);
			
			// Check if this is an image-based PDF (minimal text extracted)
			// Vision/OCR ONLY triggers for purely image-based PDFs (< 100 chars)
			// Mixed PDFs with text + images will use extracted text (faster)
			String trimmedText = text != null ? text.trim() : "";
			if (trimmedText.length() < MIN_TEXT_LENGTH) {
				log.info("PDF appears to be image-based ({} chars < {} threshold)", 
						trimmedText.length(), MIN_TEXT_LENGTH);
				log.info("Attempting OCR on first few pages (fast fallback)...");
				
				// Try quick OCR fallback (faster than Vision AI)
				String ocrText = extractTextWithOcr(doc, file.getOriginalFilename());
				
				if (ocrText != null && !ocrText.isBlank()) {
					text = ocrText;
					meta.put("extractionMethod", "OCR");
					log.info("  - OCR extracted {} chars of text", text.length());
					lines = text.split("\r?\n");
				} else {
					log.warn("OCR extraction failed, proceeding with minimal text");
					meta.put("extractionMethod", "Text (minimal)");
					errors.add("This PDF appears to be image-based. Text extraction was limited. Try uploading as images for better results.");
				}
			} else {
				meta.put("extractionMethod", "Text");
			}

			// Check if this is a question-answering request
			String question = (String) meta.get("_question");
			
			// Extract context prompt if available (contains role/persona info)
			// The frontend sends this as part of the question or we need to extract it
			// Currently frontend sends: "My role is X. Please answer as per this persona: Y. " + question (if any)
			// Or just the context prompt if no specific question
			
			// If we have a question/context, use the enhanced prompt
			if (question != null && !question.isBlank()) {
				log.info("\n+--- QUESTION-ANSWER / CONTEXT MODE ---");
				log.info("| Input: {}", question.length() > 80 ? question.substring(0, 80) + "..." : question);
				log.info("| Sending to AI for analysis...");
				log.info("+----------------------------");
				
				// Smart Truncation Strategy (Head + Tail) with 12,000 char limit
				// If small (<12k), use everything. 
				// If large, keep Intro (context) and Conclusion (results), skip the middle.
				String truncatedText;
				if (text.length() <= 12000) {
				    truncatedText = text;
				} else {
				    // Keep first 8000 (approx 2000 words) and last 4000 (approx 1000 words)
				    truncatedText = text.substring(0, 8000) 
				                  + "\n\n... [Middle content truncated for analysis latency] ...\n\n" 
				                  + text.substring(text.length() - 4000);
				}
				
				String prompt;
				
				// Check if this is just context (upload) or a specific question
				// If it's an upload with context (no specific question mark usually, or just context info)
				// We want the comprehensive summary
				boolean isJustContext = question.contains("My role is") || question.contains("persona:");
				boolean hasSpecificQuestion = question.contains("?") && !question.trim().endsWith("persona: .");
				
				// Extract persona/role context if present
				String personaContext = "";
				String actualQuestion = question;
				if (question.contains("My role is") || question.contains("persona:")) {
				    // Extract the persona part (everything before the actual question)
				    int questionMarkIdx = question.indexOf("?");
				    if (questionMarkIdx > 0 && hasSpecificQuestion) {
				        // Find where the actual question starts (look for common question starters after persona)
				        String[] questionStarters = {"What ", "How ", "Why ", "When ", "Where ", "Which ", "Can ", "Could ", "Should ", "Is ", "Are ", "Do ", "Does "};
				        int questionStartIdx = -1;
				        for (String starter : questionStarters) {
				            int idx = question.indexOf(starter);
				            if (idx > 0 && (questionStartIdx == -1 || idx < questionStartIdx)) {
				                questionStartIdx = idx;
				            }
				        }
				        if (questionStartIdx > 0) {
				            personaContext = question.substring(0, questionStartIdx).trim();
				            actualQuestion = question.substring(questionStartIdx).trim();
				        }
				    }
				}
				
				if (isJustContext && !hasSpecificQuestion) {
				    // Use the comprehensive summary prompt with the context
				    prompt = String.format(Constants.COMPREHENSIVE_ANALYSIS_PROMPT, 
				            question, // Role/Persona context
				            "",       // Additional context placeholder
				            truncatedText);
				} else {
				    // Use Q&A prompt with context - now with extracted persona
				    prompt = String.format(Constants.QA_PROMPT_WITH_CONTEXT, 
				            personaContext, // Extracted role/persona context
				            "",             // Additional context placeholder
				            actualQuestion, // The actual question without persona prefix
				            truncatedText);
				}

				if (analyzeWithAI(prompt, keyPoints, meta)) {
					log.info("[SUCCESS] AI analyzed document successfully");
					log.info("==========================================\n");
					return; // Early return with just the AI answer
				} else {
					log.warn("[ERROR] AI service unavailable for analysis");
					log.info("==========================================\n");
					// Fallback
					meta.put("_pdf_ai_summary", "Unable to analyze - AI service unavailable.");
					return;
				}
			}

			// Standard full analysis when no question
			log.info("\n+--- FULL DOCUMENT ANALYSIS MODE ---");
			log.info("| Detecting document type...");
			DocumentType docType = docTypeDetector.detectDocumentType(text, file.getOriginalFilename());
			meta.put("documentType", docType.toString());
			log.info("| Detected type: {}", docType);

			log.info("| Extracting structured data...");
			// Extract structured data (emails, phones, dates, amounts)
			extractStructuredData(text, meta);
			log.info("| Running specialized analyzer...");
			log.info("+--------------------------------");

			// Analyze based on document type using switch case
			switch (docType) {
			case RESUME:
				log.info("  - Using RESUME analyzer");
				analyzeResume(text, lines, keyPoints, errors, meta);
				break;
			case INVOICE:
				log.info("  - Using INVOICE analyzer");
				analyzeInvoice(text, lines, keyPoints, errors, meta);
				break;
			case CONTRACT:
				log.info("  - Using CONTRACT analyzer");
				analyzeContract(text, lines, keyPoints, errors, meta);
				break;
			case TECHNICAL:
				log.info("  - Using TECHNICAL analyzer");
				analyzeTechnical(text, lines, keyPoints, errors, meta);
				break;
			case REPORT:
				log.info("  - Using REPORT analyzer");
				analyzeReport(text, lines, keyPoints, errors, meta);
				break;
			case GENERAL:
			default:
				log.info("  - Using GENERAL analyzer");
				analyzeGeneral(text, lines, keyPoints, errors, meta);
				break;
			}
			log.info("[SUCCESS] PDF analysis completed");
			log.info("==========================================\n");

			// Add basic stats to meta (not keyPoints)
			meta.put("totalLines", lines.length);
			meta.put("wordCount", countWords(text));

		} catch (InvalidPasswordException e) {
			String message = passwordProvided
					? "Incorrect document password. Please verify and try again."
					: "Document is password-protected. Provide the password to analyze.";
			log.warn(message);
			keyPoints.add("Unable to analyze PDF: " + message);
			errors.add(message);
			meta.put("passwordError", message);
			meta.put("passwordProvided", passwordProvided);
		} catch (Exception e) {
			keyPoints.add("Failed to parse PDF text: " + e.getMessage());
			meta.put("parseError", true);
		}
	}

	/**
	 * Resume/CV Analysis
	 */
	private void analyzeResume(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildResumePrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		List<String> meaningfulLines = getMeaningfulLines(lines);

		// Extract candidate name (usually first line)
		if (!meaningfulLines.isEmpty()) {
			keyPoints.add("Candidate: " + meaningfulLines.get(0));
		}

		// Extract years of experience
		Pattern expPattern = Pattern.compile("(\\d+)\\+?\\s*(?:years?|yrs)", Pattern.CASE_INSENSITIVE);
		Matcher expMatcher = expPattern.matcher(text);
		if (expMatcher.find()) {
			keyPoints.add("Experience: " + expMatcher.group() + " of professional experience");
		}

		// Extract key skills
		List<String> skills = extractSkills(text);
		if (!skills.isEmpty()) {
			keyPoints.add("Key Skills: " + String.join(", ", skills.subList(0, Math.min(8, skills.size()))));
		}

		// Find sections
		List<String> sections = findSections(meaningfulLines);
		if (!sections.isEmpty()) {
			keyPoints.add("Resume Sections: " + String.join(", ", sections.subList(0, Math.min(5, sections.size()))));
		}

		// Check for current employment
		if (text.toLowerCase().contains("present") || text.toLowerCase().contains("current")) {
			keyPoints.add("Contains current employment information");
		}
	}

	/**
	 * Invoice/Financial Document Analysis
	 */
	private void analyzeInvoice(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildInvoicePrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		keyPoints.add("Document Type: Invoice/Financial Document");

		// Extract invoice number
		Pattern invoicePattern = Pattern.compile("(?:Invoice|Bill)\\s*#?\\s*:?\\s*(\\w+[-]?\\w*)",
				Pattern.CASE_INSENSITIVE);
		Matcher invMatcher = invoicePattern.matcher(text);
		if (invMatcher.find()) {
			keyPoints.add("Invoice Number: " + invMatcher.group(1));
		}

		// Extract amounts
		List<String> amounts = extractMatches(text, AMOUNT_PATTERN);
		if (!amounts.isEmpty()) {
			keyPoints.add("Financial Amounts: " + String.join(", ", amounts.subList(0, Math.min(5, amounts.size()))));
			// Try to find total
			String lowerText = text.toLowerCase();
			if (lowerText.contains("total") && !amounts.isEmpty()) {
				keyPoints.add("Total Amount: " + amounts.get(amounts.size() - 1));
			}
		}

		// Extract dates
		List<String> dates = extractMatches(text, DATE_PATTERN);
		if (!dates.isEmpty()) {
			keyPoints.add("Important Dates: " + String.join(", ", dates.subList(0, Math.min(3, dates.size()))));
		}

		// Look for payment terms
		if (text.toLowerCase().contains("due date") || text.toLowerCase().contains("payment terms")) {
			keyPoints.add("Contains payment terms and due dates");
		}
	}

	/**
	 * Contract/Legal Document Analysis
	 */
	private void analyzeContract(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildContractPrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		keyPoints.add("Document Type: Legal Contract/Agreement");

		// Look for parties
		Pattern partyPattern = Pattern.compile("between\\s+([^\\n]+?)\\s+and\\s+([^\\n]+)", Pattern.CASE_INSENSITIVE);
		Matcher partyMatcher = partyPattern.matcher(text);
		if (partyMatcher.find()) {
			keyPoints.add("Parties: " + partyMatcher.group(1).trim() + " and " + partyMatcher.group(2).trim());
		}

		// Count numbered clauses
		long clauses = Arrays.stream(lines).filter(line -> line.trim().matches("^\\d+\\.\\d+.*")).count();
		if (clauses > 0) {
			keyPoints.add("Contains " + clauses + " numbered clauses");
		}

		// Extract dates
		List<String> dates = extractMatches(text, DATE_PATTERN);
		if (!dates.isEmpty()) {
			keyPoints.add("Contract Dates: " + String.join(", ", dates.subList(0, Math.min(3, dates.size()))));
		}

		// Look for key terms
		List<String> legalTerms = Arrays.asList("liability", "indemnification", "termination", "confidentiality",
				"jurisdiction", "arbitration");
		List<String> foundTerms = legalTerms.stream().filter(term -> text.toLowerCase().contains(term))
				.collect(Collectors.toList());
		if (!foundTerms.isEmpty()) {
			keyPoints.add("Key Legal Terms: " + String.join(", ", foundTerms));
		}
	}

	/**
	 * Technical Document Analysis
	 */
	private void analyzeTechnical(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildTechnicalPrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		keyPoints.add("Document Type: Technical Documentation");

		List<String> meaningfulLines = getMeaningfulLines(lines);

		// Get title/summary
		if (!meaningfulLines.isEmpty()) {
			String summary = meaningfulLines.get(0);
			if (summary.length() > 150)
				summary = summary.substring(0, 150) + "...";
			keyPoints.add("Title: " + summary);
		}

		// Detect if it's a tutorial/guide vs API documentation
		String lowerText = text.toLowerCase();
		boolean isTutorial = lowerText.contains("tutorial") || lowerText.contains("guide")
				|| lowerText.contains("example") || lowerText.contains("pattern");

		if (isTutorial) {
			keyPoints.add("Type: Tutorial/Educational Guide");

			// Extract topics being taught
			List<String> topics = extractTechnicalTopics(text);
			if (!topics.isEmpty()) {
				keyPoints.add("Topics Covered: " + String.join(", ", topics.subList(0, Math.min(6, topics.size()))));
			}
		} else {
			keyPoints.add("Type: Technical Reference/API Documentation");
		}

		// Detect code presence
		long codeIndicators = Arrays
				.asList("public class", "function", "def ", "import ", "const ", "var ", "let ", "void ").stream()
				.filter(text::contains).count();
		if (codeIndicators > 2) {
			keyPoints.add("Contains code examples and implementations");
			meta.put("containsCode", true);
		}

		// Extract URLs
		List<String> urls = extractMatches(text, URL_PATTERN);
		if (!urls.isEmpty()) {
			keyPoints.add("References: " + urls.size() + " external links");
			meta.put("urls", urls.subList(0, Math.min(5, urls.size())));
		}

		// Find technical sections
		List<String> sections = findSections(meaningfulLines);
		if (!sections.isEmpty()) {
			keyPoints.add("Main Sections: " + String.join(", ", sections.subList(0, Math.min(5, sections.size()))));
		}

		// Only detect ACTUAL errors (stack traces, build errors), not code examples
		// Skip error detection for tutorials as they intentionally show exception
		// handling
		if (!isTutorial) {
			detectTechnicalErrors(lines, errors);
		}
	}

	/**
	 * Report/Analysis Document Analysis
	 */
	private void analyzeReport(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildReportPrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		keyPoints.add("Document Type: Report/Analysis");

		List<String> meaningfulLines = getMeaningfulLines(lines);

		// Get summary
		if (!meaningfulLines.isEmpty()) {
			String summary = meaningfulLines.get(0);
			if (summary.length() > 200)
				summary = summary.substring(0, 200) + "...";
			keyPoints.add("Summary: " + summary);
		}

		// Find sections
		List<String> sections = findSections(meaningfulLines);
		if (!sections.isEmpty()) {
			keyPoints.add("Report Sections: " + String.join(", ", sections.subList(0, Math.min(6, sections.size()))));
		}

		// Look for findings/conclusions
		if (text.toLowerCase().contains("findings")) {
			keyPoints.add("Contains findings section");
		}
		if (text.toLowerCase().contains("conclusion") || text.toLowerCase().contains("recommendations")) {
			keyPoints.add("Contains conclusions or recommendations");
		}

		// Extract key metrics/numbers
		List<String> amounts = extractMatches(text, AMOUNT_PATTERN);
		if (!amounts.isEmpty()) {
			keyPoints.add("Financial Data: " + String.join(", ", amounts.subList(0, Math.min(5, amounts.size()))));
		}
	}

	/**
	 * General Document Analysis
	 */
	private void analyzeGeneral(String text, String[] lines, List<String> keyPoints, List<String> errors,
			Map<String, Object> meta) {
		// Try AI analysis first
		if (useAI()) {
			String prompt = buildGeneralPrompt(text);
			if (analyzeWithAI(prompt, keyPoints, meta)) {
				return;
			}
		}

		// Fallback to rule-based analysis
		List<String> meaningfulLines = getMeaningfulLines(lines);

		// Get document summary
		if (!meaningfulLines.isEmpty()) {
			String summary = meaningfulLines.get(0);
			if (summary.length() > 200)
				summary = summary.substring(0, 200) + "...";
			keyPoints.add("Summary: " + summary);
		}

		// Find main topics
		Map<String, Integer> topics = extractKeyTopics(text);
		if (!topics.isEmpty()) {
			String topicsStr = topics.entrySet().stream().limit(5).map(e -> e.getKey() + " (" + e.getValue() + ")")
					.collect(Collectors.joining(", "));
			keyPoints.add("Key Topics: " + topicsStr);
		}

		// Find sections
		List<String> sections = findSections(meaningfulLines);
		if (!sections.isEmpty()) {
			keyPoints.add("Main Sections: " + String.join(", ", sections.subList(0, Math.min(5, sections.size()))));
		}

		// Detect potential issues
		detectMeaningfulErrors(meaningfulLines, errors);
	}

	private List<String> extractTechnicalTopics(String text) {
		// Common technical topics/patterns
		List<String> topics = Arrays.asList(
				// Design Patterns
				"Singleton", "Factory", "Abstract Factory", "Builder", "Prototype", "Adapter", "Bridge", "Composite",
				"Decorator", "Facade", "Flyweight", "Proxy", "Chain of Responsibility", "Command", "Iterator",
				"Mediator", "Memento", "Observer", "State", "Strategy", "Template Method", "Visitor",
				// Technologies
				"REST API", "GraphQL", "Microservices", "Kubernetes", "Docker", "Spring Boot", "React", "Angular",
				"Node.js", "Python", "Machine Learning", "Deep Learning", "Neural Network", "AWS", "Azure", "GCP",
				"Cloud Computing", "Database", "SQL", "NoSQL", "MongoDB", "PostgreSQL",
				// Concepts
				"Authentication", "Authorization", "Security", "Encryption", "Load Balancing", "Caching", "Scaling",
				"Performance");

		String lowerText = text.toLowerCase();
		return topics.stream().filter(topic -> lowerText.contains(topic.toLowerCase())).collect(Collectors.toList());
	}

	// ==================== AI Analysis Methods ====================

	private boolean useAI() {
		return aiService != null && aiService.isAvailable();
	}

	private boolean analyzeWithAI(String prompt, List<String> keyPoints, Map<String, Object> meta) {
		try {
			String analysis = aiService.analyze(prompt);

			if (analysis != null && !analysis.isEmpty()) {
				// Store clean AI summary internally for the controller to use as the main summary
				meta.put("_pdf_ai_summary", analysis);
				return true;
			}
		} catch (Exception e) {
			// Silently fall back to rule-based
		}
		return false;
	}

	private String buildResumePrompt(String text) {
		String truncated = text.length() > 8000 ? text.substring(0, 8000) : text;
		return String.format(Constants.RESUME_PROMPT, truncated);
	}

	private String buildInvoicePrompt(String text) {
		String truncated = text.length() > 6000 ? text.substring(0, 6000) : text;
		return String.format(Constants.INVOICE_PROMPT, truncated);
	}

	private String buildContractPrompt(String text) {
		String truncated = text.length() > 12000 ? text.substring(0, 12000) : text;
		return String.format(Constants.CONTRACT_PROMPT, truncated);
	}

	private String buildTechnicalPrompt(String text) {
		String truncated = text.length() > 10000 ? text.substring(0, 10000) : text;
		return String.format(Constants.TECHNICAL_PROMPT, truncated);
	}

	private String buildReportPrompt(String text) {
		String truncated = text.length() > 10000 ? text.substring(0, 10000) : text;
		return String.format(Constants.REPORT_PROMPT, truncated);
	}

	private String buildGeneralPrompt(String text) {
		String truncated = text.length() > 8000 ? text.substring(0, 8000) : text;
		return String.format(Constants.GENERAL_PROMPT, truncated);
	}

	// ==================== Helper Methods ====================

	private DocumentType detectDocumentType(String text, String filename) {
		String lower = text.toLowerCase();
		String lowerFilename = filename != null ? filename.toLowerCase() : "";

		if (lowerFilename.contains("resume") || lowerFilename.contains("cv")
				|| (lower.contains("experience") && lower.contains("skills") && lower.contains("education"))) {
			return DocumentType.RESUME;
		}
		if (lowerFilename.contains("invoice") || lowerFilename.contains("bill")
				|| (lower.contains("invoice") && lower.contains("total"))) {
			return DocumentType.INVOICE;
		}
		if (lowerFilename.contains("contract") || lowerFilename.contains("agreement")
				|| (lower.contains("agreement") && lower.contains("party"))) {
			return DocumentType.CONTRACT;
		}
		if (lowerFilename.contains("technical") || lowerFilename.contains("spec") || lower.contains("api")
				|| lower.contains("architecture")) {
			return DocumentType.TECHNICAL;
		}
		if (lowerFilename.contains("report") || lowerFilename.contains("analysis")
				|| (lower.contains("findings") && lower.contains("conclusion"))) {
			return DocumentType.REPORT;
		}

		return DocumentType.GENERAL;
	}

	private List<String> getMeaningfulLines(String[] lines) {
		return Arrays.stream(lines).map(String::trim).filter(l -> l.length() > 20).collect(Collectors.toList());
	}

	private List<String> extractSkills(String text) {
		List<String> commonSkills = Arrays.asList("java", "python", "javascript", "typescript", "react", "angular",
				"vue", "node", "spring", "boot", "docker", "kubernetes", "aws", "azure", "gcp", "mongodb", "postgresql",
				"mysql", "redis", "kafka", "microservices", "rest", "graphql", "agile", "scrum", "ci/cd", "jenkins",
				"git", "linux", "html", "css", "sql", "nosql", "devops", "machine learning", "ai", "tensorflow",
				"pytorch", "pandas", "numpy", "android", "ios", "swift", "kotlin", "c++", "c#", ".net", "go", "rust",
				"scala", "php", "ruby", "rails");

		String lowerText = text.toLowerCase();
		return commonSkills.stream().filter(lowerText::contains).collect(Collectors.toList());
	}

	private List<String> findSections(List<String> lines) {
		return lines.stream()
				.filter(line -> (line.equals(line.toUpperCase()) && line.length() > 3 && line.length() < 50)
						|| (line.endsWith(":") && line.length() < 50))
				.map(line -> line.replace(":", "").trim()).limit(10).collect(Collectors.toList());
	}

	private Map<String, Integer> extractKeyTopics(String text) {
		Set<String> stopWords = Set.of("the", "a", "an", "and", "or", "but", "in", "on", "at", "to", "for", "of",
				"with", "is", "was", "are", "this", "that");

		Map<String, Integer> wordFreq = new HashMap<>();
		Arrays.stream(text.toLowerCase().split("\\W+")).filter(word -> word.length() > 3 && !stopWords.contains(word))
				.forEach(word -> wordFreq.merge(word, 1, Integer::sum));

		return wordFreq.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(8)
				.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (e1, e2) -> e1, LinkedHashMap::new));
	}

	private void detectMeaningfulErrors(List<String> lines, List<String> errors) {
		Set<String> errorKeywords = Set.of("error", "exception", "failed", "failure", "critical", "warning", "issue");

		for (String line : lines) {
			if (errors.size() >= 10)
				break;
			String lower = line.toLowerCase();
			if (errorKeywords.stream().anyMatch(kw -> lower.contains(kw + ":") || lower.contains(kw + " "))) {
				errors.add(line.length() > 150 ? line.substring(0, 150) + "..." : line);
			}
		}
	}

	private void detectTechnicalErrors(String[] lines, List<String> errors) {
		// For technical documentation, look for ACTUAL error indicators, not code
		// examples
		for (String line : lines) {
			if (errors.size() >= 10)
				break;
			String trimmed = line.trim();
			String lower = trimmed.toLowerCase();

			// Only flag if it's a STACK TRACE (actual error), not code examples
			boolean isStackTrace = trimmed.matches("^at .*\\(.*:\\d+\\)$");

			// Look for actual error messages (not code that throws exceptions)
			boolean isActualError = (lower.startsWith("error:") || lower.startsWith("exception:")
					|| lower.contains("failed to") || lower.contains("could not")) && !trimmed.startsWith("throw") && // Exclude
																														// "throw
																														// new
																														// Exception"
																														// code
					!trimmed.contains("import") && // Exclude imports
					!trimmed.contains("catch") && // Exclude try-catch code
					!trimmed.contains("class "); // Exclude class definitions

			if (isStackTrace || isActualError) {
				errors.add(trimmed);
			}
		}
	}

	private void extractStructuredData(String text, Map<String, Object> meta) {
		// Do not include emails in metadata per user request
		List<String> phones = extractMatches(text, PHONE_PATTERN);
		List<String> dates = extractMatches(text, DATE_PATTERN);
		List<String> amounts = extractMatches(text, AMOUNT_PATTERN);

		if (!phones.isEmpty())
			meta.put("phones", phones);
		if (!dates.isEmpty())
			meta.put("dates", dates.subList(0, Math.min(5, dates.size())));
		if (!amounts.isEmpty())
			meta.put("amounts", amounts.subList(0, Math.min(5, amounts.size())));
	}

	private List<String> extractMatches(String text, Pattern pattern) {
		List<String> matches = new ArrayList<>();
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			matches.add(matcher.group());
		}
		return matches;
	}

	private int countWords(String text) {
		return text.split("\\s+").length;
	}
	
	/**
	 * Extract text from image-based PDF using OCR (fast fallback)
	 * Only processes first 3 pages to keep analysis fast.
	 */
	private String extractTextWithOcr(PDDocument doc, String filename) {
		try {
			StringBuilder extractedContent = new StringBuilder();
			PDFRenderer renderer = new PDFRenderer(doc);
			
			// Limit to first 3 pages for speed (OCR is faster than Vision but still takes time)
			int maxPages = Math.min(doc.getNumberOfPages(), 3);
			
			log.info("Running OCR on first {} pages...", maxPages);
			
			for (int page = 0; page < maxPages; page++) {
				try {
					// Render page to image at 150 DPI (balance quality vs speed)
					BufferedImage image = renderer.renderImageWithDPI(page, 150, ImageType.RGB);
					
					String ocrContent = imageAnalysisService.extractTextFromBufferedImage(image);
					if (ocrContent != null && !ocrContent.isBlank()) {
						if (maxPages > 1) {
							extractedContent.append("--- Page ").append(page + 1).append(" ---\n");
						}
						extractedContent.append(ocrContent).append("\n\n");
					}
				} catch (Exception e) {
					log.warn("OCR failed for page {}: {}", page + 1, e.getMessage());
				}
			}
			
			if (doc.getNumberOfPages() > maxPages) {
				extractedContent.append("\n[Note: OCR performed on first ").append(maxPages)
						.append(" pages only. Total pages: ").append(doc.getNumberOfPages()).append("]\n");
			}
			
			String result = extractedContent.toString().trim();
			return result.isEmpty() ? null : result;
			
		} catch (Exception e) {
			log.error("OCR extraction failed: {}", e.getMessage());
			return null;
		}
	}

}

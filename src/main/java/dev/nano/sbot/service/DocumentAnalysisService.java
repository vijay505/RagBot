package dev.nano.sbot.service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import dev.nano.sbot.model.DocumentAnalysisResponse;

/**
 * Service for analyzing various document formats including Excel, Word, PowerPoint.
 * Extracts content and metadata from documents for AI-powered analysis.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class DocumentAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(DocumentAnalysisService.class);

    @Autowired
    PdfAnalysisService pdfAnalysisService;

    @Autowired
    SqlAnalysisService sqlAnalysisService;

    @Autowired
    ImageAnalysisService imageAnalysisService;

    @Autowired
    LogAnalysisService logAnalysisService;

    @Autowired
    StructuredDataAnalysisService structuredDataAnalysisService;

    @Autowired
    CodeAnalysisService codeAnalysisService;

    @Autowired
    CentralizedAIService aiService;

    @Autowired
    DocumentIngestionService documentIngestionService;

    public DocumentAnalysisService(PdfAnalysisService pdfAnalysisService, SqlAnalysisService sqlAnalysisService,
            ImageAnalysisService imageAnalysisService, LogAnalysisService logAnalysisService,
            StructuredDataAnalysisService structuredDataAnalysisService, CodeAnalysisService codeAnalysisService,
            CentralizedAIService aiService, DocumentIngestionService documentIngestionService) {
        this.pdfAnalysisService = pdfAnalysisService;
        this.sqlAnalysisService = sqlAnalysisService;
        this.imageAnalysisService = imageAnalysisService;
        this.logAnalysisService = logAnalysisService;
        this.structuredDataAnalysisService = structuredDataAnalysisService;
        this.codeAnalysisService = codeAnalysisService;
        this.aiService = aiService;
        this.documentIngestionService = documentIngestionService;
    }

    public DocumentAnalysisResponse analyze(MultipartFile file) throws Exception {
        return analyze(file, null, null, null);
    }

    public DocumentAnalysisResponse analyze(MultipartFile file, String question) throws Exception {
        return analyze(file, question, null, null);
    }

    public DocumentAnalysisResponse analyze(MultipartFile file, String question, String password) throws Exception {
        return analyze(file, question, password, null);
    }

    public DocumentAnalysisResponse analyze(MultipartFile file, String question, String password, String username)
            throws Exception {
        log.info("\n");
        log.info("+================================================================+");
        log.info("|               DOCUMENT ANALYSIS SERVICE - UPLOAD               |");
        log.info("+================================================================+");

        String filename = Optional.ofNullable(file.getOriginalFilename()).orElse("document");
        String ext = getExtension(filename).toLowerCase(Locale.ROOT);

        log.info("File: {}", filename);
        log.info("Size: {} bytes ({} KB)", file.getSize(), file.getSize() / 1024);
        log.info("Type: {}", ext.toUpperCase());
        boolean questionMode = question != null && !question.isBlank();
        boolean passwordProvided = password != null && !password.isBlank();
        log.info("Question mode: {}", questionMode ? "Yes (concise answer)" : "No (full analysis)");
        if (passwordProvided) {
            log.info("Password supplied for protected document handling");
        }

        String content = new String(file.getBytes(), StandardCharsets.UTF_8);
        String[] lines = content.split("\r?\n");

        List<String> keyPoints = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, Object> metadata = new LinkedHashMap<>();

        // Auto-ingest document into knowledge base for future RAG
        boolean ingested = false;
        try {
            if (!"log".equalsIgnoreCase(ext)) { // Logs are handled separately by LogAnalysisService
                log.info("Auto-ingesting document into knowledge base: {}", filename);
                documentIngestionService.ingestFile(file);
                ingested = true;
            }
        } catch (Exception e) {
            log.warn("Failed to auto-ingest document: {}", e.getMessage());
            errors.add("Document ingestion failed (Analysis still successful): " + e.getMessage());
        }

        // Add visual confirmation of ingestion
        if (ingested) {
            keyPoints.add("✅ Document ingested into Knowledge Base. You can now chat about it!");
        }

        metadata.put("filename", filename);
        metadata.put("sizeBytes", file.getSize());
        metadata.put("type", ext);
        if (passwordProvided) {
            metadata.put("passwordProvided", true);
        }

        // propagate optional question into metadata so analyzers can use it
        if (questionMode) {
            metadata.put("_question", question);
        }

        // propagate username into metadata for role-based persona support
        if (username != null && !username.isBlank()) {
            metadata.put("_username", username);
            log.info("Username: {} (will use role-based persona)", username);
        }

        log.info("\n+--- ROUTING TO ANALYZER ---");
        switch (ext) {
            case "log":
                log.info("| Analyzer: LOG FILE ANALYZER");
                log.info("+---------------------------");
                logAnalysisService.analyzeLog(file, keyPoints, errors, metadata);
                break;
            case "csv":
                log.info("| Analyzer: CSV ANALYZER");
                log.info("+---------------------------");
                analyzeCsv(lines, keyPoints, metadata);
                break;
            case "sql":
                log.info("| Analyzer: SQL ANALYZER");
                log.info("+---------------------------");
                sqlAnalysisService.analyzeSql(content, lines, keyPoints, errors, metadata);
                break;
            case "pdf":
                log.info("| Analyzer: PDF ANALYZER (AI-powered)");
                log.info("+---------------------------");
                pdfAnalysisService.analyzePdf(file, keyPoints, errors, metadata, password);
                break;
            case "xls":
            case "xlsx":
                log.info("| Analyzer: EXCEL ANALYZER");
                log.info("+---------------------------");
                analyzeExcel(file, keyPoints, metadata);
                break;
            case "docx":
                log.info("| Analyzer: WORD DOCUMENT ANALYZER (Apache POI)");
                log.info("+---------------------------");
                analyzeDocx(file, keyPoints, errors, metadata);
                break;
            case "pptx":
                log.info("| Analyzer: POWERPOINT ANALYZER (Apache POI)");
                log.info("+---------------------------");
                analyzePptx(file, keyPoints, errors, metadata);
                break;
            case "png":
            case "jpg":
            case "jpeg":
            case "gif":
            case "bmp":
            case "tiff":
            case "tif":
                log.info("| Analyzer: IMAGE ANALYZER (OCR + AI)");
                log.info("+---------------------------");
                imageAnalysisService.analyzeImage(file, keyPoints, errors, metadata);
                break;
            case "json":
                log.info("| Analyzer: JSON ANALYZER");
                log.info("+---------------------------");
                structuredDataAnalysisService.analyzeJson(file, keyPoints, metadata);
                break;
            case "xml":
            case "html":
            case "htm":
                log.info("| Analyzer: MARKUP ANALYZER");
                log.info("+---------------------------");
                codeAnalysisService.analyzeMarkup(file, ext, keyPoints, metadata);
                break;
            case "yaml":
            case "yml":
                log.info("| Analyzer: YAML ANALYZER");
                log.info("+---------------------------");
                structuredDataAnalysisService.analyzeYaml(file, keyPoints, metadata);
                break;
            case "java":
            case "py":
            case "js":
            case "ts":
            case "cpp":
            case "c":
            case "cs":
            case "go":
            case "rs":
            case "rb":
            case "php":
                log.info("| Analyzer: CODE ANALYZER");
                log.info("+---------------------------");
                codeAnalysisService.analyzeCode(file, ext, keyPoints, metadata);
                break;
            default:
                log.info("| Analyzer: PLAIN TEXT ANALYZER (fallback)");
                log.info("+---------------------------");
                keyPoints.add("File type ." + ext + " treated as plain text.");
                simpleTextSummary(lines, keyPoints, metadata);
                if (lines.length > 0 && lines[0].startsWith("PK")) {
                    errors.add(
                            "This appears to be a binary Office file (e.g., .docx/.xlsx) opened as text. Use proper parser.");
                }
        }

        // For images, prefer the Vision AI analysis as the primary summary
        Object visionAnalysis = metadata.get("visionAnalysis");
        boolean isImage = ext.matches("(?i)jpg|jpeg|png|gif|bmp|tiff|tif|webp");

        DocumentAnalysisResponse resp = new DocumentAnalysisResponse();
        if (isImage && visionAnalysis instanceof String && !((String) visionAnalysis).isBlank()) {
            // Use Vision AI analysis as the main summary for images
            resp.summary = formatForDisplay((String) visionAnalysis);
        } else {
            // Check if we have a generic ai_summary (e.g. from simpleTextSummary or other
            // analyzers)
            Object aiSummary = metadata.get("ai_summary");
            if (aiSummary instanceof String && !((String) aiSummary).isBlank()) {
                resp.summary = formatForDisplay((String) aiSummary);
            } else {
                // Check for PDF-specific AI summary
                Object pdfAiSummary = metadata.get("_pdf_ai_summary");
                if (pdfAiSummary instanceof String && !((String) pdfAiSummary).isBlank()) {
                    resp.summary = formatForDisplay((String) pdfAiSummary);
                } else {
                    resp.summary = buildSummary(ext, keyPoints, errors, metadata);
                }
            }
        }
        // Sanitize key points for readability
        List<String> formattedPoints = new ArrayList<>();
        for (String kp : keyPoints) {
            // For images, skip adding vision analysis to keyPoints since it's now the
            // summary
            if (isImage && kp.startsWith("Vision AI Analysis:")) {
                continue;
            }
            formattedPoints.add(formatForDisplay(kp));
        }
        // If a direct question was asked, keep the response concise: omit verbose key
        // points
        if (questionMode) {
            resp.keyPoints = List.of();
        } else {
            resp.keyPoints = formattedPoints;
        }
        resp.errors = errors;
        resp.metadata = metadata;
        return resp;
    }

    private void analyzeCsv(String[] lines, List<String> keyPoints, Map<String, Object> meta) {
        if (lines.length == 0) {
            keyPoints.add("Empty CSV document.");
            return;
        }
        String header = lines[0];
        String[] cols = header.split(",");
        meta.put("columns", Arrays.asList(cols));
        meta.put("rowCount", Math.max(0, lines.length - 1));
        keyPoints.add("CSV with " + cols.length + " columns and " + (lines.length - 1) + " data rows.");
        if (lines.length > 1) {
            keyPoints.add("First data row sample: " + lines[1]);
        }

        // Generate AI summary for CSV content
        if (lines.length > 0 && aiService.isAvailable()) {
            StringBuilder csvContent = new StringBuilder();
            // Include header and first 50 rows for analysis (to stay within token limits)
            int maxRows = Math.min(lines.length, 51);
            for (int i = 0; i < maxRows; i++) {
                csvContent.append(lines[i]).append("\n");
            }
            if (lines.length > 51) {
                csvContent.append("... [").append(lines.length - 51).append(" more rows]\n");
            }

            String question = (String) meta.get("_question");
            String prompt = buildPrompt(question, csvContent.toString());
            String truncatedPrompt = smartTruncate(prompt, question, 12000);

            String analysis = aiService.analyze(truncatedPrompt);
            if (analysis != null) {
                keyPoints.add("AI Analysis: " + analysis);
                meta.put("ai_summary", analysis);
            }
        }
    }

    private void analyzeExcel(MultipartFile file, List<String> keyPoints, Map<String, Object> meta) throws Exception {
        StringBuilder excelContent = new StringBuilder();
        try (InputStream is = file.getInputStream(); Workbook workbook = WorkbookFactory.create(is)) {
            List<String> sheets = new ArrayList<>();
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                sheets.add(workbook.getSheetAt(i).getSheetName());
            }
            meta.put("sheets", sheets);
            keyPoints.add("Excel workbook with " + sheets.size() + " sheet(s): " + String.join(", ", sheets));

            // Inspect first sheet: header row + sample data
            if (workbook.getNumberOfSheets() > 0) {
                Sheet sheet = workbook.getSheetAt(0);
                Row header = sheet.getRow(sheet.getFirstRowNum());
                if (header != null) {
                    List<String> headers = new ArrayList<>();
                    for (Cell c : header) {
                        headers.add(getCellString(c));
                    }
                    meta.put("headers", headers);
                    keyPoints.add("Headers: " + String.join(", ", headers));
                    excelContent.append(String.join(",", headers)).append("\n");
                }
                // Sample first data row after header
                int firstDataRow = sheet.getFirstRowNum() + 1;
                Row data = sheet.getRow(firstDataRow);
                if (data != null) {
                    List<String> sample = new ArrayList<>();
                    for (Cell c : data) {
                        sample.add(getCellString(c));
                    }
                    keyPoints.add("First data row: " + String.join(", ", sample));
                }

                // Extract more rows for AI summary (up to 50 data rows)
                int maxRows = Math.min(sheet.getLastRowNum() + 1, sheet.getFirstRowNum() + 51);
                for (int rowNum = sheet.getFirstRowNum() + 1; rowNum < maxRows; rowNum++) {
                    Row row = sheet.getRow(rowNum);
                    if (row != null) {
                        List<String> rowData = new ArrayList<>();
                        for (Cell c : row) {
                            rowData.add(getCellString(c));
                        }
                        excelContent.append(String.join(",", rowData)).append("\n");
                    }
                }
                int totalRows = sheet.getLastRowNum() - sheet.getFirstRowNum();
                if (totalRows > 50) {
                    excelContent.append("... [").append(totalRows - 50).append(" more rows]\n");
                }
            }
        } catch (Exception e) {
            keyPoints.add("Failed to parse Excel: " + e.getMessage());
            meta.put("parseError", true);
        }

        // Generate AI summary for Excel content
        String content = excelContent.toString().trim();
        if (!content.isEmpty() && aiService.isAvailable()) {
            String question = (String) meta.get("_question");
            String prompt = buildPrompt(question, content);
            String truncatedPrompt = smartTruncate(prompt, question, 12000);

            String analysis = aiService.analyze(truncatedPrompt);
            if (analysis != null) {
                keyPoints.add("AI Analysis: " + analysis);
                meta.put("ai_summary", analysis);
            }
        }
    }

    private String getCellString(Cell cell) {
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                return String.valueOf(cell.getNumericCellValue());
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                try {
                    return cell.getStringCellValue();
                } catch (Exception e) {
                    return String.valueOf(cell.getNumericCellValue());
                }
            default:
                return "";
        }
    }

    private void simpleTextSummary(String[] lines, List<String> keyPoints, Map<String, Object> meta) {
        int nonEmpty = 0;
        StringBuilder fullText = new StringBuilder();

        for (String line : lines) {
            if (!line.trim().isEmpty()) {
                nonEmpty++;
                fullText.append(line).append("\n");
            }
        }

        keyPoints.add("Approx. " + nonEmpty + " non-empty lines.");
        if (lines.length > 0) {
            keyPoints.add("Intro snippet: " + lines[0]);
        }

        // Use AI analysis if available and there's content
        String textContent = fullText.toString().trim();
        if (!textContent.isEmpty() && aiService.isAvailable()) {
            String question = (String) meta.get("_question");

            // Detect if this is just context (role/persona info) vs an actual question
            // Context typically contains: "My role is", "persona:", "Please answer as per"
            // Actual questions contain a question mark or specific ask
            boolean isJustContext = false;
            if (question != null && !question.isBlank()) {
                String lowerQuestion = question.toLowerCase();
                isJustContext = (lowerQuestion.contains("my role is") || lowerQuestion.contains("persona:") || lowerQuestion.contains("please answer as per"))
                        && !question.contains("?");
            }

            // If it's just context (no specific question), use summary mode
            String effectiveQuestion = isJustContext ? null : question;

            // Use buildPrompt to generate appropriate prompt
            String prompt = buildPrompt(effectiveQuestion, textContent);

            // Use Smart Truncation
            String truncatedPrompt = smartTruncate(prompt, effectiveQuestion, 12000);

            String analysis = aiService.analyze(truncatedPrompt);
            if (analysis != null) {
                keyPoints.add("AI Analysis: " + analysis);
                meta.put("ai_summary", analysis);
            }
        }
    }

    private String buildSummary(String type, List<String> points, List<String> errors, Map<String, Object> meta) {
        StringBuilder sb = new StringBuilder();
        sb.append("Document Type: ").append(type).append("\n\n");
        // Provide a concise overview without duplicating detailed sections
        if (!points.isEmpty()) {
            sb.append("Overview: ").append(points.get(0)).append("\n");
            if (points.size() > 1) {
                sb.append("Additional insights available below.\n");
            }
        } else {
            sb.append("No key points extracted.\n");
        }

        // Log-specific logic: check for errors found IN the log file
        if ("log".equalsIgnoreCase(type)) {
            @SuppressWarnings("unchecked")
            Map<String, Integer> counts = (Map<String, Integer>) meta.get("errorCounts");
            int logErrors = (counts != null)
                    ? (counts.getOrDefault("error", 0) + counts.getOrDefault("critical", 0))
                    : 0;

            if (logErrors > 0) {
                sb.append(logErrors).append(" errors/critical issues detected in log.\n");
            } else if (errors.isEmpty()) {
                sb.append("No critical errors detected in log.\n");
            }
        } else {
            // Generic logic
            if (errors.isEmpty()) {
                sb.append("No errors detected.\n");
            } else {
                sb.append("Errors detected; see list below.\n");
            }
        }
        return formatForDisplay(sb.toString());
    }

    // Normalize LLM/markdown outputs into readable text for UI
    private String formatForDisplay(String text) {
        if (text == null || text.isEmpty())
            return text;
        String s = text;
        // Remove bold markers
        s = s.replace("**", "");
        // Normalize bullet symbols
        s = s.replace("•", "-");
        // Collapse multiple blank lines
        s = s.replaceAll("\n{3,}", "\n\n");
        // Trim trailing whitespace
        s = s.trim();
        return s;
    }

    private String buildPrompt(String question, String content) {
        if (question != null && !question.isBlank()) {
            // Check if question contains persona/role context
            String personaContext = "";
            String actualQuestion = question;
            
            if (question.contains("My role is") || question.contains("persona:")) {
                // Extract the persona part (everything before the actual question)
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
            
            StringBuilder prompt = new StringBuilder();
            
            // Add persona context if present
            if (!personaContext.isEmpty()) {
                prompt.append("USER CONTEXT AND PERSONA:\n")
                      .append(personaContext).append("\n\n")
                      .append("IMPORTANT: Tailor your response to the user's role and expertise level. ")
                      .append("Focus on aspects most relevant to their responsibilities.\n\n");
            }
            
            // Direct question - answer specifically without extra structure
            prompt.append("You are analyzing SELECTED EXCERPTS from a larger document. ")
                  .append("Answer the following question directly and concisely based ONLY on the excerpts provided below. ")
                  .append("Do NOT make assumptions about missing sections or information not present in the text. ")
                  .append("If the answer cannot be found in the provided excerpts, explicitly state: 'I cannot answer based on the available context.'\n\n")
                  .append("Question: ").append(actualQuestion).append("\n\n")
                  .append("--- EXCERPTS FROM DOCUMENT ---\n").append(content);
            
            return prompt.toString();
        } else {
            // No question - provide a summary
            return "Provide a brief summary of this document in 2-3 paragraphs. Focus on the main topic and key information.\n\n"
                    +
                    "Document Content:\n" + content;
        }
    }

    private String smartTruncate(String text, String question, int maxLength) {
        if (text.length() <= maxLength)
            return text;

        // 1. SUMMARY MODE (No Question)
        // Use Head (60%) + Tail (40%) strategy
        if (question == null || question.isBlank()) {
            int head = (int) (maxLength * 0.6);
            int tail = maxLength - head;
            return text.substring(0, head)
                    + "\n\n... [Middle content truncated] ...\n\n"
                    + text.substring(text.length() - tail);
        }

        // 2. Q&A MODE (Smart Context Selection)
        // Identify keywords and prioritize chunks that contain them
        try {
            java.util.Set<String> keywords = java.util.Arrays.stream(question.toLowerCase().split("\\W+"))
                    .filter(w -> w.length() > 3) // Ignore short words (is, the, etc.)
                    .collect(java.util.stream.Collectors.toSet());

            // If no specific keywords found, fallback to standard truncation
            if (keywords.isEmpty())
                return text.substring(0, maxLength);

            // Split text into chunks (Paragraphs)
            String[] chunks = text.split("\n\\s*\n");
            if (chunks.length < 3)
                chunks = text.split("(?<=\\.)"); // Fallback to sentences

            // Score chunks
            List<ContextChunk> scoredChunks = new ArrayList<>();
            for (int i = 0; i < chunks.length; i++) {
                String chunk = chunks[i];
                long matches = java.util.Arrays.stream(chunk.toLowerCase().split("\\W+"))
                        .filter(keywords::contains)
                        .count();
                scoredChunks.add(new ContextChunk(i, chunk, matches));
            }

            // Sort by Score (High relevance first)
            scoredChunks.sort((a, b) -> Long.compare(b.score, a.score));

            // Select chunks until limit reached
            List<ContextChunk> selected = new ArrayList<>();
            int currentLen = 0;
            // Always include first chunk (intro) if possible
            if (scoredChunks.size() > 0 && scoredChunks.get(0).index != 0) {
                // Try to force find the intro chunk
                for (ContextChunk c : scoredChunks) {
                    if (c.index == 0) {
                        selected.add(c);
                        currentLen += c.content.length();
                        break;
                    }
                }
            }

            for (ContextChunk cc : scoredChunks) {
                if (selected.contains(cc))
                    continue;
                if (currentLen + cc.content.length() > maxLength)
                    break;
                selected.add(cc);
                currentLen += cc.content.length();
            }

            // Re-sort by original index to maintain reading flow
            selected.sort(java.util.Comparator.comparingInt(c -> c.index));

            return selected.stream().map(c -> c.content).collect(java.util.stream.Collectors.joining("\n...\n"));

        } catch (Exception e) {
            log.warn("Smart truncation failed, falling back to simple: {}", e.getMessage());
            return text.substring(0, maxLength);
        }
    }

    private static class ContextChunk {
        int index;
        String content;
        long score;

        ContextChunk(int i, String c, long s) {
            index = i;
            content = c;
            score = s;
        }
    }

    private String getExtension(String name) {
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1) : "txt";
    }

    private void analyzeDocx(MultipartFile file, List<String> keyPoints, List<String> errors, Map<String, Object> meta)
            throws Exception {
        try (InputStream is = file.getInputStream(); XWPFDocument doc = new XWPFDocument(is)) {
            StringBuilder text = new StringBuilder();
            int paragraphCount = 0;
            final int[] tableCount = { 0 }; // Use array to allow modification in lambda

            for (XWPFParagraph paragraph : doc.getParagraphs()) {
                String paraText = paragraph.getText();
                if (paraText != null && !paraText.trim().isEmpty()) {
                    text.append(paraText).append("\n");
                    paragraphCount++;
                }
            }

            // Extract text from tables
            doc.getTables().forEach(table -> {
                tableCount[0]++; // Now allowed!
                table.getRows().forEach(row -> {
                    row.getTableCells().forEach(cell -> {
                        String cellText = cell.getText();
                        if (cellText != null && !cellText.trim().isEmpty()) {
                            text.append(cellText).append("\t");
                        }
                    });
                    text.append("\n");
                });
            });

            String fullText = text.toString().trim();
            int approxWords = fullText.isEmpty() ? 0 : fullText.split("\\s+").length;

            meta.put("paragraphs", paragraphCount);
            meta.put("tables", tableCount[0]);
            meta.put("approxWords", approxWords);
            if (!fullText.isEmpty()) {
                meta.put("preview", fullText.length() > 500 ? fullText.substring(0, 500) + "..." : fullText);
            }

            keyPoints.add("Microsoft Word document (.docx) with " + paragraphCount + " paragraphs");
            if (tableCount[0] > 0)
                keyPoints.add("Contains " + tableCount[0] + " table(s)");
            keyPoints.add("Approximate word count: " + approxWords);

            if (!fullText.isEmpty() && aiService.isAvailable()) {
                String question = (String) meta.get("_question");

                // Detect if this is just context (role/persona info) vs an actual question
                boolean isJustContext = false;
                if (question != null && !question.isBlank()) {
                    String lowerQuestion = question.toLowerCase();
                    isJustContext = (lowerQuestion.contains("my role is") || lowerQuestion.contains("persona:") || lowerQuestion.contains("please answer as per"))
                            && !question.contains("?");
                }

                // If it's just context (no specific question), use summary mode
                String effectiveQuestion = isJustContext ? null : question;

                // Use buildPrompt to generate appropriate prompt
                String prompt = buildPrompt(effectiveQuestion, fullText);

                // Use Smart Truncation
                String truncatedPrompt = smartTruncate(prompt, effectiveQuestion, 12000);

                String analysis = aiService.analyze(truncatedPrompt);
                if (analysis != null) {
                    keyPoints.add("AI Analysis: " + analysis);
                    meta.put("ai_summary", analysis);
                }
            } else if (approxWords == 0) {
                keyPoints.add("Warning: No readable text extracted (may be image-based or protected)");
            }

        } catch (Exception e) {
            log.warn("Failed to parse DOCX: {}", e.getMessage());
            errors.add("Could not extract text from DOCX: " + e.getMessage());
            keyPoints.add("Failed to parse Word document (possibly corrupted or password-protected)");
        }
    }

    private void analyzePptx(MultipartFile file, List<String> keyPoints, List<String> errors, Map<String, Object> meta)
            throws Exception {
        try (InputStream is = file.getInputStream(); XMLSlideShow ppt = new XMLSlideShow(is)) {
            int slideCount = ppt.getSlides().size();
            int shapeCount = 0;
            StringBuilder text = new StringBuilder();

            for (XSLFSlide slide : ppt.getSlides()) {
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape) {
                        XSLFTextShape textShape = (XSLFTextShape) shape;
                        String slideText = textShape.getText();
                        if (slideText != null && !slideText.trim().isEmpty()) {
                            text.append(slideText).append("\n");
                            shapeCount++;
                        }
                    }
                }
            }

            String fullText = text.toString().trim();
            int approxWords = fullText.isEmpty() ? 0 : fullText.split("\\s+").length;

            meta.put("slides", slideCount);
            meta.put("textShapes", shapeCount);
            meta.put("approxWords", approxWords);

            keyPoints.add("PowerPoint presentation (.pptx) with " + slideCount + " slide(s)");
            keyPoints.add("Extracted text from " + shapeCount + " text elements");
            keyPoints.add("Approximate word count: " + approxWords);

            if (!fullText.isEmpty() && aiService.isAvailable()) {
                String question = (String) meta.get("_question");

                // Detect if this is just context (role/persona info) vs an actual question
                boolean isJustContext = false;
                if (question != null && !question.isBlank()) {
                    String lowerQuestion = question.toLowerCase();
                    isJustContext = (lowerQuestion.contains("my role is") || lowerQuestion.contains("persona:") || lowerQuestion.contains("please answer as per"))
                            && !question.contains("?");
                }

                // If it's just context (no specific question), use summary mode
                String effectiveQuestion = isJustContext ? null : question;

                // Use buildPrompt to generate appropriate prompt
                String prompt = buildPrompt(effectiveQuestion, fullText);

                // Use Smart Truncation
                String truncatedPrompt = smartTruncate(prompt, effectiveQuestion, 12000);

                String analysis = aiService.analyze(truncatedPrompt);
                if (analysis != null) {
                    keyPoints.add("AI Analysis: " + analysis);
                    meta.put("ai_summary", analysis);
                }
            } else if (approxWords == 0) {
                keyPoints.add("Warning: No text found (presentation may be image-heavy)");
            }

        } catch (Exception e) {
            log.warn("Failed to parse PPTX: {}", e.getMessage());
            errors.add("Could not extract text from PPTX: " + e.getMessage());
            keyPoints.add("Failed to parse PowerPoint document");
        }
    }
}

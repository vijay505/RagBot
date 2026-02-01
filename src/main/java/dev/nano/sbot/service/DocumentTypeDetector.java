package dev.nano.sbot.service;

import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Service;

@Service		
public class DocumentTypeDetector {

	    public static final int MIN_CONFIDENCE_SCORE = 5;
	    public static final int FILENAME_BOOST = 10;

	    public static final Map<String, DocumentType> FILENAME_HINTS = Map.of(
	            "invoice", DocumentType.INVOICE,
	            "bill", DocumentType.INVOICE,
	            "contract", DocumentType.CONTRACT,
	            "agreement", DocumentType.CONTRACT,
	            "resume", DocumentType.RESUME,
	            "cv", DocumentType.RESUME,
	            "report", DocumentType.REPORT
	    );

	    public static final Map<DocumentType, Map<String, Integer>> KEYWORDS = Map.of(
	            DocumentType.INVOICE, Map.of(
	                    "invoice", 5,
	                    "total", 3,
	                    "tax", 3,
	                    "amount due", 5
	            ),
	            DocumentType.CONTRACT, Map.of(
	                    "agreement", 5,
	                    "party", 3,
	                    "terms", 4,
	                    "conditions", 4,
	                    "governing law", 5
	            ),
	            DocumentType.REPORT, Map.of(
	                    "report", 4,
	                    "analysis", 4,
	                    "findings", 5,
	                    "conclusion", 5,
	                    "methodology", 4
	            ),
	            DocumentType.RESUME, Map.of(
	                    "experience", 3,
	                    "skills", 3,
	                    "education", 3,
	                    "professional summary", 5,
	                    "objective", 4
	            ),
	            DocumentType.TECHNICAL, Map.of(
	                    "api", 4,
	                    "spring boot", 5,
	                    "microservices", 5,
	                    "docker", 4,
	                    "kubernetes", 4,
	                    "github.com", 5,
	                    "code", 3
	            )
	    );

	    public DocumentType detectDocumentType(String text, String filename) {

	        if (text == null || text.isBlank()) {
	            return DocumentType.GENERAL;
	        }

	        String lowerText = text.toLowerCase();
	        String lowerFilename = filename != null ? filename.toLowerCase() : "";

	        Map<DocumentType, Integer> scores = new EnumMap<>(DocumentType.class);

	        for (DocumentType type : DocumentType.values()) {
	            scores.put(type, 0);
	        }

	        // ---------- Filename Boost (strong signal) ----------
	        Map<String, DocumentType> filenameHints = Map.of(
	                "resume", DocumentType.RESUME,
	                "cv", DocumentType.RESUME,
	                "invoice", DocumentType.INVOICE,
	                "bill", DocumentType.INVOICE,
	                "contract", DocumentType.CONTRACT,
	                "agreement", DocumentType.CONTRACT,
	                "report", DocumentType.REPORT,
	                "analysis", DocumentType.REPORT
	        );

	        filenameHints.forEach((k, v) -> {
	            if (lowerFilename.contains(k)) {
	                scores.merge(v, 10, Integer::sum);
	            }
	        });

	        // ---------- Content Scoring ----------
	        Map<DocumentType, Map<String, Integer>> keywords = Map.ofEntries(
	                Map.entry(DocumentType.RESUME, Map.of(
	                        "experience", 3,
	                        "skills", 3,
	                        "education", 3,
	                        "professional summary", 5,
	                        "objective", 4
	                )),
	                Map.entry(DocumentType.INVOICE, Map.of(
	                        "invoice number", 10,
	                        "invoice date", 10,
	                        "invoice", 5,
	                        "amount due", 5,
	                        "bill to", 5,
	                        "payment terms", 5,
	                        "subtotal", 4,
	                        "tax", 2
	                )),
	                Map.entry(DocumentType.CONTRACT, Map.of(
	                        "agreement", 5,
	                        "party", 3,
	                        "terms", 4,
	                        "conditions", 4,
	                        "governing law", 5
	                )),
	                Map.entry(DocumentType.TECHNICAL, Map.ofEntries(
	                        Map.entry("javascript", 8),
	                        Map.entry("function", 5),
	                        Map.entry("method", 4),
	                        Map.entry("parameter", 5),
	                        Map.entry("return value", 5),
	                        Map.entry("api", 6),
	                        Map.entry("class", 4),
	                        Map.entry("syntax", 5),
	                        Map.entry("code", 4),
	                        Map.entry("spring boot", 5),
	                        Map.entry("microservices", 5),
	                        Map.entry("docker", 4),
	                        Map.entry("kubernetes", 4),
	                        Map.entry("architecture", 4)
	                )),
	                Map.entry(DocumentType.REPORT, Map.of(
	                        "analysis", 4,
	                        "findings", 5,
	                        "conclusion", 5,
	                        "methodology", 4
	                ))
	        );

	        keywords.forEach((type, words) ->
	                words.forEach((word, weight) -> {
	                    if (lowerText.contains(word)) {
	                        scores.merge(type, weight, Integer::sum);
	                    }
	                })
	        );

	        // ---------- Decide ----------
	        return scores.entrySet()
	                .stream()
	                .max(Map.Entry.comparingByValue())
	                .filter(e -> e.getValue() >= 5)   // confidence threshold
	                .map(Map.Entry::getKey)
	                .orElse(DocumentType.GENERAL);
	    }

	    
	    /**
		 * Document type enumeration
		 */
		public enum DocumentType {
			INVOICE, CONTRACT, REPORT, RESUME, TECHNICAL, GENERAL
		}
}

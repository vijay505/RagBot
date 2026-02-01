package dev.nano.sbot.service;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.segment.TextSegment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Semantic document chunking service for improved RAG retrieval.
 * Splits documents based on semantic boundaries rather than fixed character counts.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class SemanticChunkingService implements DocumentSplitter {

    private static final Logger log = LoggerFactory.getLogger(SemanticChunkingService.class);

    // Configuration
    private static final int MIN_CHUNK_SIZE = 200;   // Minimum characters per chunk
    private static final int MAX_CHUNK_SIZE = 1000;  // Maximum characters per chunk (good for most embedding models)
    private static final int OVERLAP_SIZE = 100;     // ~10% overlap for context preservation

    // Patterns for semantic boundaries (in order of preference)
    private static final Pattern SECTION_HEADER = Pattern.compile("(?m)^#{1,6}\\s+.+$|^[A-Z][A-Z\\s]+:?$|^\\d+\\.\\s+[A-Z]");
    private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\n\\n+");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+(?=[A-Z])");
    private static final Pattern LIST_ITEM = Pattern.compile("(?m)^\\s*[-*]\\s+|^\\s*\\d+\\.\\s+");

    @Override
    public List<TextSegment> split(Document document) {
        String text = document.text();
        Metadata metadata = document.metadata();
        
        log.info("Starting semantic chunking. Document size: {} chars", text.length());

        List<TextSegment> segments = new ArrayList<>();
        
        // Step 1: Try to split by sections first
        List<String> sections = splitBySections(text);
        
        for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
            String section = sections.get(sectionIndex);
            
            if (section.length() <= MAX_CHUNK_SIZE) {
                // Section fits in one chunk
                if (section.length() >= MIN_CHUNK_SIZE) {
                    segments.add(createSegment(section, metadata, sectionIndex, segments.size()));
                } else if (!segments.isEmpty()) {
                    // Merge small section with previous
                    TextSegment lastSegment = segments.get(segments.size() - 1);
                    String merged = lastSegment.text() + "\n\n" + section;
                    if (merged.length() <= MAX_CHUNK_SIZE) {
                        segments.set(segments.size() - 1, createSegment(merged, lastSegment.metadata(), sectionIndex, segments.size() - 1));
                    } else {
                        segments.add(createSegment(section, metadata, sectionIndex, segments.size()));
                    }
                } else {
                    segments.add(createSegment(section, metadata, sectionIndex, segments.size()));
                }
            } else {
                // Section too large - split by paragraphs
                List<String> paragraphs = splitByParagraphs(section);
                StringBuilder currentChunk = new StringBuilder();
                
                for (String paragraph : paragraphs) {
                    if (currentChunk.length() + paragraph.length() + 2 <= MAX_CHUNK_SIZE) {
                        if (currentChunk.length() > 0) {
                            currentChunk.append("\n\n");
                        }
                        currentChunk.append(paragraph);
                    } else {
                        // Save current chunk and start new one
                        if (currentChunk.length() >= MIN_CHUNK_SIZE) {
                            segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, segments.size()));
                        }
                        
                        // Handle paragraph that's too large
                        if (paragraph.length() > MAX_CHUNK_SIZE) {
                            List<TextSegment> subSegments = splitLargeParagraph(paragraph, metadata, sectionIndex, segments.size());
                            segments.addAll(subSegments);
                            currentChunk = new StringBuilder();
                        } else {
                            currentChunk = new StringBuilder(paragraph);
                        }
                    }
                }
                
                // Don't forget the last chunk
                if (currentChunk.length() >= MIN_CHUNK_SIZE) {
                    segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, segments.size()));
                } else if (currentChunk.length() > 0 && !segments.isEmpty()) {
                    // Try to merge with previous
                    TextSegment lastSegment = segments.get(segments.size() - 1);
                    String merged = lastSegment.text() + "\n\n" + currentChunk;
                    if (merged.length() <= MAX_CHUNK_SIZE) {
                        segments.set(segments.size() - 1, createSegment(merged, lastSegment.metadata(), sectionIndex, segments.size() - 1));
                    } else {
                        segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, segments.size()));
                    }
                }
            }
        }

        // Add overlap between chunks for context preservation
        segments = addOverlap(segments);

        log.info("Semantic chunking complete. Created {} chunks from {} chars", segments.size(), text.length());
        
        return segments;
    }

    /**
     * Split by section headers (markdown headers, uppercase titles, numbered sections)
     */
    private List<String> splitBySections(String text) {
        List<String> sections = new ArrayList<>();
        
        // Find all section boundaries
        String[] parts = SECTION_HEADER.split(text);
        java.util.regex.Matcher matcher = SECTION_HEADER.matcher(text);
        
        int partIndex = 0;
        while (matcher.find()) {
            if (partIndex < parts.length && !parts[partIndex].trim().isEmpty()) {
                sections.add(parts[partIndex].trim());
            }
            // Add the header as start of next section
            if (partIndex + 1 < parts.length) {
                String nextSection = matcher.group() + "\n" + parts[partIndex + 1];
                if (!nextSection.trim().isEmpty()) {
                    sections.add(nextSection.trim());
                }
            }
            partIndex += 2;
        }
        
        // If no sections found, treat whole text as one section
        if (sections.isEmpty()) {
            sections.add(text.trim());
        }
        
        return sections;
    }

    /**
     * Split by paragraphs
     */
    private List<String> splitByParagraphs(String text) {
        List<String> paragraphs = new ArrayList<>();
        String[] parts = PARAGRAPH_BREAK.split(text);
        
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }
        
        return paragraphs;
    }

    /**
     * Split a large paragraph by sentences
     */
    private List<TextSegment> splitLargeParagraph(String paragraph, Metadata metadata, int sectionIndex, int startChunkIndex) {
        List<TextSegment> segments = new ArrayList<>();
        
        String[] sentences = SENTENCE_END.split(paragraph);
        StringBuilder currentChunk = new StringBuilder();
        
        for (String sentence : sentences) {
            if (currentChunk.length() + sentence.length() + 1 <= MAX_CHUNK_SIZE) {
                if (currentChunk.length() > 0) {
                    currentChunk.append(" ");
                }
                currentChunk.append(sentence.trim());
            } else {
                if (currentChunk.length() >= MIN_CHUNK_SIZE) {
                    segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, startChunkIndex + segments.size()));
                }
                
                // Handle very long sentences
                if (sentence.length() > MAX_CHUNK_SIZE) {
                    // Force split at word boundaries
                    List<TextSegment> wordSplits = forceWordSplit(sentence, metadata, sectionIndex, startChunkIndex + segments.size());
                    segments.addAll(wordSplits);
                    currentChunk = new StringBuilder();
                } else {
                    currentChunk = new StringBuilder(sentence.trim());
                }
            }
        }
        
        if (currentChunk.length() > 0) {
            segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, startChunkIndex + segments.size()));
        }
        
        return segments;
    }

    /**
     * Force split at word boundaries for very long text
     */
    private List<TextSegment> forceWordSplit(String text, Metadata metadata, int sectionIndex, int startChunkIndex) {
        List<TextSegment> segments = new ArrayList<>();
        String[] words = text.split("\\s+");
        StringBuilder currentChunk = new StringBuilder();
        
        for (String word : words) {
            if (currentChunk.length() + word.length() + 1 <= MAX_CHUNK_SIZE) {
                if (currentChunk.length() > 0) {
                    currentChunk.append(" ");
                }
                currentChunk.append(word);
            } else {
                if (currentChunk.length() > 0) {
                    segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, startChunkIndex + segments.size()));
                }
                currentChunk = new StringBuilder(word);
            }
        }
        
        if (currentChunk.length() > 0) {
            segments.add(createSegment(currentChunk.toString(), metadata, sectionIndex, startChunkIndex + segments.size()));
        }
        
        return segments;
    }

    /**
     * Add overlap between chunks for context preservation
     */
    private List<TextSegment> addOverlap(List<TextSegment> segments) {
        if (segments.size() <= 1 || OVERLAP_SIZE <= 0) {
            return segments;
        }

        List<TextSegment> overlappedSegments = new ArrayList<>();
        
        for (int i = 0; i < segments.size(); i++) {
            TextSegment current = segments.get(i);
            String text = current.text();
            
            // Add overlap from previous chunk at the beginning
            if (i > 0) {
                String prevText = segments.get(i - 1).text();
                String overlap = getEndOverlap(prevText, OVERLAP_SIZE);
                if (!overlap.isEmpty() && !text.startsWith(overlap)) {
                    text = "..." + overlap + "\n\n" + text;
                }
            }
            
            // Create new segment with updated metadata
            Metadata newMetadata = current.metadata().copy();
            newMetadata.put("chunkIndex", String.valueOf(i));
            newMetadata.put("totalChunks", String.valueOf(segments.size()));
            
            overlappedSegments.add(TextSegment.from(text, newMetadata));
        }
        
        return overlappedSegments;
    }

    /**
     * Get the last N characters of text, breaking at word boundary
     */
    private String getEndOverlap(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        
        int start = text.length() - maxLength;
        // Find word boundary
        while (start < text.length() && !Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        
        return text.substring(start);
    }

    /**
     * Create a text segment with enhanced metadata
     */
    private TextSegment createSegment(String text, Metadata originalMetadata, int sectionIndex, int chunkIndex) {
        Metadata metadata = originalMetadata.copy();
        metadata.put("sectionIndex", String.valueOf(sectionIndex));
        metadata.put("chunkIndex", String.valueOf(chunkIndex));
        metadata.put("charCount", String.valueOf(text.length()));
        
        return TextSegment.from(text, metadata);
    }
}

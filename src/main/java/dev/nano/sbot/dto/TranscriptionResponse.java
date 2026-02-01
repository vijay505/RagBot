package dev.nano.sbot.dto;

import java.util.List;

/**
 * DTO for audio/video transcription response
 */
public class TranscriptionResponse {
    
    private String text;
    private Double duration;
    private String language;
    private List<Segment> segments;
    private String status;
    private String filename;

    // Getters and Setters
    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public Double getDuration() {
        return duration;
    }

    public void setDuration(Double duration) {
        this.duration = duration;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public List<Segment> getSegments() {
        return segments;
    }

    public void setSegments(List<Segment> segments) {
        this.segments = segments;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    /**
     * Represents a segment of transcribed text with timestamps
     */
    public static class Segment {
        private double start;
        private double end;
        private String text;

        public Segment() {}

        public Segment(double start, double end, String text) {
            this.start = start;
            this.end = end;
            this.text = text;
        }

        public double getStart() {
            return start;
        }

        public void setStart(double start) {
            this.start = start;
        }

        public double getEnd() {
            return end;
        }

        public void setEnd(double end) {
            this.end = end;
        }

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }
    }
}

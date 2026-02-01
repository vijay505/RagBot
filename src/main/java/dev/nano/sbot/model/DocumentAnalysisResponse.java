package dev.nano.sbot.model;

import java.util.List;
import java.util.Map;

public class DocumentAnalysisResponse {
    public String summary;
    public List<String> keyPoints;
    public List<String> errors;
    public Map<String, Object> metadata;
}

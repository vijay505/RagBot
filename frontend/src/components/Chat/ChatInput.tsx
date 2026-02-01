import React from 'react';

interface ChatInputProps {
  inputQuestion: string;
  setInputQuestion: (value: string) => void;
  handleAskQuestion: (e?: React.FormEvent<HTMLFormElement>) => void;
  loading: boolean;
  error: string;
  onClearError?: () => void;
  handleAttachment: () => void;
  handleVoiceInput: () => void;
  selectedModel: string;
  onModelChange: (model: string) => void;
  availableModels: string[];
  modelsLoading: boolean;
}

const ChatInput: React.FC<ChatInputProps> = ({
  inputQuestion,
  setInputQuestion,
  handleAskQuestion,
  loading,
  error,
  onClearError,
  handleAttachment,
  handleVoiceInput,
  selectedModel,
  onModelChange,
  availableModels,
  modelsLoading
}) => {
  // Auto-clear error after 8 seconds
  React.useEffect(() => {
    if (error && !error.includes('Listening')) {
      const timer = setTimeout(() => {
        if (onClearError) onClearError();
      }, 8000);
      return () => clearTimeout(timer);
    }
  }, [error, onClearError]);
  return (
    <div style={{
      padding: '16px 30px 20px',
      backgroundColor: 'white'
    }}>
      {error && (
        <div style={{
          maxWidth: '900px',
          margin: '0 auto 15px auto',
          padding: '10px 15px',
          backgroundColor: error.includes('Listening') ? '#d1ecf1' : '#f8d7da',
          color: error.includes('Listening') ? '#0c5460' : '#721c24',
          borderRadius: '6px',
          fontSize: '14px',
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center'
        }}>
          <span>{error}</span>
          {onClearError && !error.includes('Listening') && (
            <button
              onClick={onClearError}
              style={{
                background: 'none',
                border: 'none',
                cursor: 'pointer',
                fontSize: '18px',
                color: '#721c24',
                padding: '0 0 0 10px',
                lineHeight: 1
              }}
              title="Dismiss"
            >
              ×
            </button>
          )}
        </div>
      )}
      <form onSubmit={handleAskQuestion} style={{ maxWidth: '900px', margin: '0 auto' }}>
        <div style={{
          position: 'relative',
          display: 'flex',
          alignItems: 'center',
          gap: '8px',
          backgroundColor: '#f8f9fa',
          borderRadius: '24px',
          padding: '8px 12px',
          border: '1px solid #dee2e6'
        }}>
          {/* Attachment Button */}
          <button
            type="button"
            onClick={handleAttachment}
            disabled={loading}
            style={{
              background: 'none',
              border: 'none',
              cursor: loading ? 'not-allowed' : 'pointer',
              padding: '8px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              color: '#6c757d',
              fontSize: '20px',
              opacity: loading ? 0.5 : 1
            }}
            title="Attach document"
          >
            <i className="fas fa-paperclip"></i>
          </button>

          {/* Text Input */}
          <input
            type="text"
            value={inputQuestion}
            onChange={(e) => setInputQuestion(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter' && !e.shiftKey) {
                e.preventDefault();
                if (!loading && inputQuestion.trim()) {
                  handleAskQuestion();
                }
              }
            }}
            placeholder="Ask anything about your documents..."
            disabled={loading}
            style={{
              flex: 1,
              border: 'none',
              outline: 'none',
              backgroundColor: 'transparent',
              fontSize: 'inherit',
              padding: '8px 4px',
              color: '#212529',
              fontFamily: 'inherit'
            }}
          />

          {/* Model Selector - Gemini-style, left of mic */}
          <select
            id="model-select"
            value={selectedModel}
            onChange={(e) => onModelChange(e.target.value)}
            disabled={modelsLoading || loading}
            style={{
              padding: '6px 12px',
              borderRadius: '20px',
              border: '1px solid transparent',
              fontSize: '13px',
              backgroundColor: '#f8f9fa',
              cursor: modelsLoading || loading ? 'not-allowed' : 'pointer',
              color: '#5f6368',
              outline: 'none',
              fontWeight: 500,
              transition: 'all 0.2s'
            }}
            onMouseEnter={(e) => {
              if (!loading && !modelsLoading) {
                e.currentTarget.style.backgroundColor = '#e8eaed';
                e.currentTarget.style.borderColor = '#dadce0';
              }
            }}
            onMouseLeave={(e) => {
              e.currentTarget.style.backgroundColor = '#f8f9fa';
              e.currentTarget.style.borderColor = 'transparent';
            }}
            title="Select AI model"
          >
            <option value="">Default (qwen2.5:3b)</option>
            {availableModels.map((model) => (
              <option key={model} value={model}>
                {model}
              </option>
            ))}
          </select>

          {/* Microphone Button */}
          <button
            type="button"
            onClick={handleVoiceInput}
            disabled={loading}
            style={{
              background: 'none',
              border: 'none',
              cursor: loading ? 'not-allowed' : 'pointer',
              padding: '8px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              color: '#6c757d',
              fontSize: '20px',
              opacity: loading ? 0.5 : 1
            }}
            title="Voice input"
          >
            <i className="fas fa-microphone"></i>
          </button>

          {/* Send Button */}
          <button
            type="submit"
            disabled={loading || !inputQuestion.trim()}
            style={{
              backgroundColor: loading || !inputQuestion.trim() ? '#dee2e6' : '#0066CC',
              color: 'white',
              border: 'none',
              borderRadius: '50%',
              width: '36px',
              height: '36px',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              cursor: loading || !inputQuestion.trim() ? 'not-allowed' : 'pointer',
              fontSize: '18px',
              transition: 'all 0.2s ease'
            }}
            title="Send message"
          >
            {loading ? '⏳' : <i className="fas fa-paper-plane"></i>}
          </button>
        </div>
      </form>

      {/* AI Disclaimer */}
      <div style={{
        textAlign: 'center',
        marginTop: '12px',
        fontSize: '12px',
        color: '#9ca3af'
      }}>
        AI can make mistakes. Verify important information from source citations.
      </div>
    </div>
  );
};

export default ChatInput;

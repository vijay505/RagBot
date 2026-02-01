import React, { useState, useEffect, useRef } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Message } from '../../types';
import { gitlabApi } from '../../services/api';

interface ChatWindowProps {
  messages: Message[];
  loading: boolean;
  onPostToGitLab?: (url: string, content: string) => Promise<void>;
  onRephrase?: (msg: Message) => Promise<void>;
}

const MessageBubble: React.FC<{
  msg: Message,
  onPostToGitLab?: (url: string, content: string) => Promise<void>,
  onRephrase?: (msg: Message) => Promise<void>
}> = ({ msg, onPostToGitLab, onRephrase }) => {
  const [isEditing, setIsEditing] = useState(false);
  const [editContent, setEditContent] = useState(msg.content);
  const [isPosting, setIsPosting] = useState(false);
  const [postStatus, setPostStatus] = useState<'idle' | 'success' | 'error'>('idle');
  const [isRephrasing, setIsRephrasing] = useState(false);

  const handlePost = async () => {
    if (!onPostToGitLab || !msg.metadata?.url) return;
    setIsPosting(true);
    try {
      await onPostToGitLab(msg.metadata.url, editContent);
      setPostStatus('success');
      setIsEditing(false);
    } catch (err) {
      setPostStatus('error');
    } finally {
      setIsPosting(false);
    }
  };

  const handleRephraseLocal = async () => {
    if (!onRephrase) return;
    setIsRephrasing(true);
    try {
      await onRephrase(msg);
    } catch (err) {
      console.error('Rephrase failed:', err);
    } finally {
      setIsRephrasing(false);
    }
  };

  const isGitLabReview = msg.metadata?.type === 'gitlab-review';
  const isGitLabRephrased = msg.metadata?.type === 'gitlab-rephrased';
  const hasGitLabControls = isGitLabReview || isGitLabRephrased;

  return (
    <div
      style={{
        marginBottom: '20px',
        display: 'flex',
        flexDirection: 'column',
        alignItems: msg.role === 'user' ? 'flex-end' : 'flex-start'
      }}
    >
      <div
        className={`message-bubble ${msg.role === 'user' ? 'user-message' : 'assistant-message'}`}
        style={{
          backgroundColor: msg.role === 'user' ? '#0066CC' : 'white',
          color: msg.role === 'user' ? 'white' : '#212529',
          border: msg.role === 'assistant' ? '1px solid #dee2e6' : 'none',
          borderTopLeftRadius: msg.role === 'assistant' ? '0' : '12px',
          borderTopRightRadius: msg.role === 'user' ? '0' : '12px',
          width: (isGitLabReview || isGitLabRephrased) ? '100%' : 'auto',
          maxWidth: (isGitLabReview || isGitLabRephrased) ? '100%' : '80%'
        }}
      >
        {(isGitLabReview || isGitLabRephrased) && msg.metadata?.mrNumber && (
          <div style={{
            fontSize: '12px',
            fontWeight: 'bold',
            color: '#6c757d',
            marginBottom: '8px',
            textTransform: 'uppercase',
            display: 'flex',
            alignItems: 'center',
            gap: '5px'
          }}>
            <span style={{ fontSize: '16px' }}></span>
            Merge Request #{msg.metadata.mrNumber}
          </div>
        )}

        {isEditing ? (
          <textarea
            value={editContent}
            onChange={(e) => setEditContent(e.target.value)}
            style={{
              width: '100%',
              minHeight: '200px',
              border: 'none',
              outline: 'none',
              fontFamily: 'inherit',
              fontSize: '14px',
              padding: '10px',
              resize: 'vertical'
            }}
          />
        ) : (
          <div className="markdown-body">
            <ReactMarkdown remarkPlugins={[remarkGfm]}>
              {editContent}
            </ReactMarkdown>
          </div>
        )}
      </div>

      {hasGitLabControls && msg.role === 'assistant' && (
        <div style={{ marginTop: '8px', display: 'flex', gap: '10px' }}>
          {isEditing ? (
            <>
              <button
                onClick={() => {
                  setEditContent(msg.content);
                  setIsEditing(false);
                }}
                className="btn btn-sm btn-outline-secondary"
                disabled={isPosting || isRephrasing}
              >
                Cancel
              </button>
              <button
                onClick={() => setIsEditing(false)}
                className="btn btn-sm btn-primary"
                disabled={isPosting || isRephrasing}
              >
                Save Preview
              </button>
            </>
          ) : (
            <>
              <button
                onClick={() => setIsEditing(true)}
                className="btn btn-sm btn-outline-primary"
                disabled={postStatus === 'success' || isRephrasing}
              >
                {isGitLabRephrased ? 'Edit Preview' : 'Edit Review'}
              </button>

              {isGitLabReview && (
                <button
                  onClick={handleRephraseLocal}
                  className="btn btn-sm btn-outline-primary"
                  disabled={isRephrasing}
                >
                  {isRephrasing ? '✨ Rephrasing...' : '✨ Rephrase'}
                </button>
              )}
            </>
          )}

          {isGitLabRephrased && (
            <button
              onClick={handlePost}
              className={`btn btn-sm ${postStatus === 'success' ? 'btn-success' : 'btn-primary'}`}
              disabled={isPosting || isRephrasing || postStatus === 'success'}
            >
              {isPosting ? 'Posting...' : postStatus === 'success' ? '✓ Posted to GitLab' : 'Post to GitLab'}
            </button>
          )}

          {postStatus === 'error' && (
            <span style={{ color: '#dc3545', fontSize: '12px', alignSelf: 'center' }}>
              Failed to post. Check console.
            </span>
          )}
        </div>
      )}
    </div>
  );
};

const ChatWindow: React.FC<ChatWindowProps> = ({ messages, loading, onPostToGitLab, onRephrase }) => {
  const messagesEndRef = useRef<HTMLDivElement>(null);

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    scrollToBottom();
  }, [messages, loading]);

  return (
    <div style={{
      flex: 1,
      overflowY: 'auto',
      padding: '30px',
      backgroundColor: '#f8f9fa'
    }}>
      {messages.length === 0 ? (
        <div style={{
          textAlign: 'center',
          color: '#6c757d',
          marginTop: '100px'
        }}>
          <div style={{ fontSize: '48px', marginBottom: '20px' }}>💬</div>
          <h2 style={{ marginBottom: '10px', color: '#495057' }}>DocuMind RAG</h2>
          <p>Ask anything about your documents...</p>
        </div>
      ) : (
        <div style={{ maxWidth: '900px', margin: '0 auto', padding: '0 12px' }}>
          {messages.map((msg, idx) => (
            <MessageBubble
              key={idx}
              msg={msg}
              onPostToGitLab={onPostToGitLab}
              onRephrase={onRephrase}
            />
          ))}
          {loading && (
            <div style={{ textAlign: 'center', color: '#6c757d', marginTop: '20px' }}>
              <div className="spinner-border spinner-border-sm" role="status">
                <span className="sr-only"></span>
              </div>
              <span style={{ marginLeft: '10px' }}>Thinking...</span>
            </div>
          )}
          <div ref={messagesEndRef} />
        </div>
      )}
    </div>
  );
};

export default ChatWindow;

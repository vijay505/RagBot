import React from 'react';

interface ChatSession {
  conversationId: number; // Database ID - primary identifier
  title: string;
  timestamp: Date;
  messages: { role: 'user' | 'assistant'; content: string }[];
}

interface ChatHistoryProps {
  chatSessions: ChatSession[];
  currentConversationId: number | null;
  showChatHistory: boolean;
  sidebarCollapsed: boolean;
  onToggleChatHistory: () => void;
  onNewChat: () => void;
  onLoadChat: (conversationId: number) => void;
  onDeleteChat: (conversationId: number) => void;
}

const ChatHistory: React.FC<ChatHistoryProps> = ({
  chatSessions,
  currentConversationId,
  showChatHistory,
  sidebarCollapsed,
  onToggleChatHistory,
  onNewChat,
  onLoadChat,
  onDeleteChat
}) => {
  if (sidebarCollapsed) {
    return (
      <div 
        onClick={onToggleChatHistory}
        style={{ 
          display: 'flex', 
          justifyContent: 'center', 
          alignItems: 'center',
          padding: '10px 0',
          cursor: 'pointer',
          borderRadius: '8px'
        }}
        className="kb-item"
        title="Chat History"
      >
        <i className="fas fa-comments" style={{ color: '#6c757d', fontSize: '18px' }}></i>
      </div>
    );
  }

  return (
    <>
      <div 
        onClick={onToggleChatHistory}
        style={{ 
          display: 'flex', 
          justifyContent: 'space-between', 
          alignItems: 'center',
          marginBottom: '8px',
          cursor: 'pointer',
          padding: '4px 0'
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          <i className={`fas fa-chevron-${showChatHistory ? 'down' : 'right'}`} 
             style={{ color: '#6c757d', fontSize: '10px' }}></i>
          <i className="fas fa-comments" style={{ color: '#6c757d', fontSize: '12px' }}></i>
          <span style={{
            fontSize: '11px',
            color: '#6c757d',
            fontWeight: '600',
            textTransform: 'uppercase',
            letterSpacing: '0.5px'
          }}>Chat History</span>
        </div>
        <button
          onClick={(e) => {
            e.stopPropagation();
            onNewChat();
          }}
          style={{ 
            cursor: 'pointer', 
            fontSize: '14px',
            color: '#6c757d',
            background: 'none',
            border: 'none',
            width: '24px',
            height: '24px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            borderRadius: '4px'
          }}
          title="New Chat"
        >
          <i className="fas fa-plus"></i>
        </button>
      </div>

      {showChatHistory && (
        <div style={{ maxHeight: '150px', overflowY: 'auto' }}>
          {chatSessions.length === 0 ? (
            <div style={{ 
              fontSize: '12px', 
              color: '#9ca3af', 
              padding: '8px',
              textAlign: 'center' 
            }}>
              No chat history yet
            </div>
          ) : (
            chatSessions.map(session => (
              <div
                key={session.conversationId}
                onClick={() => onLoadChat(session.conversationId)}
                style={{
                  padding: '8px',
                  marginBottom: '4px',
                  borderRadius: '6px',
                  cursor: 'pointer',
                  backgroundColor: currentConversationId === session.conversationId ? '#e8eaed' : 'transparent',
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center'
                }}
                className="kb-item"
              >
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ 
                    fontSize: '12px',
                    fontWeight: '500',
                    color: '#1a1a2e',
                    overflow: 'hidden', 
                    textOverflow: 'ellipsis', 
                    whiteSpace: 'nowrap'
                  }}>
                    {session.title}
                  </div>
                  <div style={{ 
                    fontSize: '10px', 
                    color: '#6c757d',
                    marginTop: '2px'
                  }}>
                    {new Date(session.timestamp).toLocaleDateString()}
                  </div>
                </div>
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    onDeleteChat(session.conversationId);
                  }}
                  style={{
                    background: 'none',
                    border: 'none',
                    color: '#9ca3af',
                    cursor: 'pointer',
                    padding: '4px',
                    fontSize: '12px'
                  }}
                  title="Delete chat"
                >
                  <i className="fas fa-trash"></i>
                </button>
              </div>
            ))
          )}
        </div>
      )}
    </>
  );
};

export default ChatHistory;

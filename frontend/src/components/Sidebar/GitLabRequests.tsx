import React from 'react';

export interface GitLabRequestItem {
  id: string;
  name: string;
  url: string;
  status: 'indexed' | 'indexing' | 'transcribing';
  type: 'merge_request' | 'commit' | 'repository';
}

interface GitLabRequestsProps {
  items: GitLabRequestItem[];
  showGitLabRequests: boolean;
  sidebarCollapsed: boolean;
  showAddGitLab: boolean;
  newGitLabUrl: string;
  addingGitLab: boolean;
  onToggleGitLabRequests: () => void;
  onDeleteRequest: (id: string) => void;
  onSelectRequest: (item: GitLabRequestItem) => void;
  onExpandSidebar: () => void;
  onSetShowAddGitLab: (show: boolean) => void;
  onSetNewGitLabUrl: (url: string) => void;
  onAddGitLabRequest: () => void;
}

const GitLabRequests: React.FC<GitLabRequestsProps> = ({
  items,
  showGitLabRequests,
  sidebarCollapsed,
  showAddGitLab,
  newGitLabUrl,
  addingGitLab,
  onToggleGitLabRequests,
  onDeleteRequest,
  onSelectRequest,
  onExpandSidebar,
  onSetShowAddGitLab,
  onSetNewGitLabUrl,
  onAddGitLabRequest,
}) => {
  if (sidebarCollapsed) {
    return (
      <div 
        onClick={() => { onExpandSidebar(); onToggleGitLabRequests(); }}
        style={{ 
          display: 'flex', 
          justifyContent: 'center', 
          alignItems: 'center',
          padding: '10px 0',
          cursor: 'pointer',
          borderRadius: '8px'
        }}
        className="kb-item"
        title="GitLab Reviews"
      >
        <i className="fab fa-gitlab" style={{ color: '#6c757d', fontSize: '18px' }}></i>
      </div>
    );
  }

  return (
    <>
      <div 
        onClick={onToggleGitLabRequests}
        style={{ 
          display: 'flex', 
          justifyContent: 'space-between', 
          alignItems: 'center',
          padding: '4px 0',
          cursor: 'pointer',
          marginBottom: '12px',
          flexShrink: 0
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          <i className={`fas fa-chevron-${showGitLabRequests ? 'down' : 'right'}`} 
             style={{ color: '#6c757d', fontSize: '10px' }}></i>
          <i className="fab fa-gitlab" style={{ color: '#6c757d', fontSize: '12px' }}></i>
          <span style={{ 
            fontSize: '11px', 
            color: '#6c757d', 
            fontWeight: '600',
            textTransform: 'uppercase',
            letterSpacing: '0.5px'
          }}>GitLab Reviews</span>
        </div>
      </div>

      {showGitLabRequests && (
        <div style={{ 
          flex: 1, 
          overflowY: 'auto', 
          minHeight: 0,
          maxHeight: '200px',
          marginBottom: '8px'
        }}>
          {items.length === 0 ? (
            <div style={{ padding: '8px', fontSize: '12px', color: '#9ca3af', textAlign: 'center' }}>
              No active code reviews
            </div>
          ) : (
            items.map(item => (
              <div 
                key={item.id}
                className="kb-item"
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  padding: '10px 8px',
                  borderRadius: '6px',
                  cursor: 'pointer',
                  marginBottom: '4px',
                  fontSize: '13px',
                  color: '#1a1a2e',
                  fontWeight: '500'
                }}
                onClick={() => onSelectRequest(item)}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '8px', overflow: 'hidden' }}>
                    <i className={`fas ${item.type === 'merge_request' ? 'fa-code-branch' : 'fa-code'}`} 
                       style={{ color: item.type === 'merge_request' ? '#8b5cf6' : '#6b7280', fontSize: '14px' }}></i>
                    <span style={{ 
                        whiteSpace: 'nowrap', 
                        overflow: 'hidden', 
                        textOverflow: 'ellipsis',
                        maxWidth: '160px'
                    }}>
                        {item.name}
                    </span>
                </div>
                
                {item.status === 'indexing' ? (
                  <div style={{ 
                    width: '12px', 
                    height: '12px', 
                    border: '2px solid #0066CC', 
                    borderTopColor: 'transparent',
                    borderRadius: '50%',
                    animation: 'spin 1s linear infinite'
                  }} />
                ) : (
                <button
                    onClick={(e) => { e.stopPropagation(); onDeleteRequest(item.id); }}
                    className="kb-item-delete"
                    style={{
                        background: 'none',
                        border: 'none',
                        color: '#9ca3af',
                        cursor: 'pointer',
                        padding: '4px',
                        fontSize: '12px',
                        opacity: 0,
                        transition: 'opacity 0.2s'
                    }}
                    title="Remove review"
                >
                    <i className="fas fa-trash"></i>
                </button>
                )}
              </div>
            ))
          )}
        </div>
      )}

      {/* Add Review Request - Always visible when expanded */}
      {showGitLabRequests && (
        <div style={{ flexShrink: 0 }}>
          {showAddGitLab ? (
            <div style={{ 
              backgroundColor: 'white', 
              padding: '12px',
              borderRadius: '8px',
              border: '1px solid #e8eaed'
            }}>
              <input
                type="text"
                placeholder="Paste MR URL..."
                value={newGitLabUrl}
                onChange={(e) => onSetNewGitLabUrl(e.target.value)}
                style={{
                  width: '100%',
                  padding: '10px 12px',
                  border: '1px solid #e8eaed',
                  borderRadius: '6px',
                  fontSize: '13px',
                  marginBottom: '8px',
                  outline: 'none',
                  fontFamily: 'inherit'
                }}
                onKeyDown={(e) => e.key === 'Enter' && onAddGitLabRequest()}
                onFocus={(e) => e.target.style.borderColor = '#0066CC'}
                onBlur={(e) => e.target.style.borderColor = '#e8eaed'}
              />
              <div style={{ display: 'flex', gap: '8px', marginTop: '8px' }}>
                <button
                  onClick={() => {
                    onSetShowAddGitLab(false);
                    onSetNewGitLabUrl('');
                  }}
                  disabled={addingGitLab}
                  style={{
                    flex: 1,
                    padding: '8px 16px',
                    backgroundColor: 'white',
                    color: addingGitLab ? '#9ca3af' : '#6c757d',
                    border: '1px solid #e8eaed',
                    borderRadius: '6px',
                    fontSize: '13px',
                    cursor: addingGitLab ? 'not-allowed' : 'pointer',
                    fontWeight: '500'
                  }}
                >
                  Cancel
                </button>
                <button
                  onClick={onAddGitLabRequest}
                  disabled={addingGitLab || !newGitLabUrl.trim()}
                  style={{
                    flex: 1,
                    padding: '8px 16px',
                    backgroundColor: (addingGitLab || !newGitLabUrl.trim()) ? '#e8eaed' : '#0066CC',
                    color: (addingGitLab || !newGitLabUrl.trim()) ? '#9ca3af' : 'white',
                    border: 'none',
                    borderRadius: '6px',
                    fontSize: '13px',
                    cursor: (addingGitLab || !newGitLabUrl.trim()) ? 'not-allowed' : 'pointer',
                    fontWeight: '500',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '6px'
                  }}
                >
                    {addingGitLab ? (
                    <>
                      <div style={{ 
                        width: '12px', 
                        height: '12px', 
                        border: '2px solid #9ca3af', 
                        borderTopColor: 'transparent',
                        borderRadius: '50%',
                        animation: 'spin 1s linear infinite'
                      }} />
                      Processing...
                    </>
                  ) : (
                    'Review'
                  )}
                </button>
              </div>
            </div>
          ) : (
            <button 
                onClick={() => onSetShowAddGitLab(true)}
                style={{
                    width: '100%',
                    padding: '10px',
                    backgroundColor: 'transparent',
                    border: 'none',
                    fontSize: '13px',
                    color: '#6c757d',
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '8px'
                }}
            >
                <i className="fas fa-plus" style={{ fontSize: '14px' }}></i>
                Add Review Request
            </button>
          )}
        </div>
      )}
    </>
  );
};
export default GitLabRequests;

import React, { useState } from 'react';
import { getDocumentViewUrl } from '../../services/api';

export interface KnowledgeBaseItem {
  id: string;
  name: string;
  type: 'pdf' | 'text' | 'url' | 'image' | 'audio' | 'video';
  status: 'indexed' | 'indexing' | 'transcribing';
  hasFile?: boolean;
}

// File extensions by category
export const FILE_EXTENSIONS = {
  documents: '.pdf,.txt,.md,.doc,.docx,.rtf,.odt',
  spreadsheets: '.xls,.xlsx,.csv,.ods',
  presentations: '.ppt,.pptx,.odp',
  images: '.png,.jpg,.jpeg,.gif,.bmp,.tiff,.tif,.webp,.svg',
  audio: '.mp3,.wav,.m4a,.ogg,.flac,.aac,.wma',
  video: '.mp4,.mov,.avi,.mkv,.webm,.m4v',
  code: '.js,.ts,.jsx,.tsx,.java,.py,.cpp,.c,.h,.cs,.go,.rs,.rb,.php,.sh,.bat,.ps1,.html,.htm,.css,.scss,.json,.xml,.yaml,.yml,.sql,.properties,.conf,.config,.ini,.log',
};

export const ALL_FILE_EXTENSIONS = Object.values(FILE_EXTENSIONS).join(',');

// Helper to get file type from filename
export const getFileType = (filename: string): KnowledgeBaseItem['type'] => {
  const ext = filename.toLowerCase().split('.').pop() || '';
  if (ext === 'pdf') return 'pdf';
  if (['png', 'jpg', 'jpeg', 'gif', 'bmp', 'tiff', 'tif', 'webp', 'svg'].includes(ext)) return 'image';
  if (['mp3', 'wav', 'm4a', 'ogg', 'flac', 'aac', 'wma'].includes(ext)) return 'audio';
  if (['mp4', 'mov', 'avi', 'mkv', 'webm', 'm4v'].includes(ext)) return 'video';
  return 'text';
};

// Helper to check if file is audio/video
export const isAudioVideoFile = (filename: string): boolean => {
  const type = getFileType(filename);
  return type === 'audio' || type === 'video';
};

// Helper to get icon for file type
const getFileIcon = (type: KnowledgeBaseItem['type']): { icon: string; color: string } => {
  switch (type) {
    case 'pdf': return { icon: 'fa-file-pdf', color: '#ef4444' };
    case 'image': return { icon: 'fa-file-image', color: '#8b5cf6' };
    case 'audio': return { icon: 'fa-file-audio', color: '#f59e0b' };
    case 'video': return { icon: 'fa-file-video', color: '#10b981' };
    case 'url': return { icon: 'fa-link', color: '#0066CC' };
    default: return { icon: 'fa-file-alt', color: '#6c757d' };
  }
};

// Helper to get display label for file type
const getTypeLabel = (type: KnowledgeBaseItem['type']): string => {
  switch (type) {
    case 'pdf': return 'PDF';
    case 'image': return 'Image';
    case 'audio': return 'Audio';
    case 'video': return 'Video';
    case 'url': return 'URL';
    default: return 'Document';
  }
};

interface KnowledgeBaseProps {
  kbItems: KnowledgeBaseItem[];
  showKnowledgeBase: boolean;
  sidebarCollapsed: boolean;
  showAddUrl: boolean;
  newUrl: string;
  addingUrl: boolean;
  analyzeAfterUpload: boolean;
  onToggleKnowledgeBase: () => void;
  onSetShowAddUrl: (show: boolean) => void;
  onSetNewUrl: (url: string) => void;
  onAddUrl: () => void;
  onDeleteKbItem: (id: string) => void;
  onFileUpload: (e: React.ChangeEvent<HTMLInputElement>, analyzeAfterUpload: boolean) => void;
  onExpandSidebar: () => void;
  onToggleAnalyzeAfterUpload: () => void;
}

const KnowledgeBase: React.FC<KnowledgeBaseProps> = ({
  kbItems,
  showKnowledgeBase,
  sidebarCollapsed,
  showAddUrl,
  newUrl,
  addingUrl,
  analyzeAfterUpload,
  onToggleKnowledgeBase,
  onSetShowAddUrl,
  onSetNewUrl,
  onAddUrl,
  onDeleteKbItem,
  onFileUpload,
  onExpandSidebar,
  onToggleAnalyzeAfterUpload
}) => {
  const [isDragOver, setIsDragOver] = useState(false);

  // Handle drag events
  const handleDragOver = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragOver(true);
  };

  const handleDragLeave = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragOver(false);
  };

  const handleDrop = (e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragOver(false);
    
    const files = e.dataTransfer.files;
    if (files.length > 0) {
      // Create a synthetic event with the dropped files
      const syntheticEvent = {
        target: { files, value: '' }
      } as unknown as React.ChangeEvent<HTMLInputElement>;
      onFileUpload(syntheticEvent, analyzeAfterUpload);
    }
  };

  if (sidebarCollapsed) {
    return (
      <div 
        onClick={() => { onExpandSidebar(); onToggleKnowledgeBase(); }}
        style={{ 
          display: 'flex', 
          justifyContent: 'center', 
          alignItems: 'center',
          padding: '10px 0',
          cursor: 'pointer',
          borderRadius: '8px'
        }}
        className="kb-item"
        title="Knowledge Base"
      >
        <i className="fas fa-layer-group" style={{ color: '#6c757d', fontSize: '18px' }}></i>
      </div>
    );
  }

  return (
    <>
      <div 
        onClick={onToggleKnowledgeBase}
        style={{ 
          display: 'flex', 
          justifyContent: 'space-between', 
          alignItems: 'center',
          marginBottom: '8px',
          cursor: 'pointer',
          padding: '4px 0',
          flexShrink: 0
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          <i className={`fas fa-chevron-${showKnowledgeBase ? 'down' : 'right'}`} 
             style={{ color: '#6c757d', fontSize: '10px' }}></i>
          <i className="fas fa-layer-group" style={{ color: '#6c757d', fontSize: '12px' }}></i>
          <span style={{
            fontSize: '11px',
            color: '#6c757d',
            fontWeight: '600',
            textTransform: 'uppercase',
            letterSpacing: '0.5px'
          }}>Knowledge Base</span>
        </div>
        <label htmlFor="kbFileUpload" 
          onClick={(e) => e.stopPropagation()}
          style={{ 
            cursor: 'pointer', 
            fontSize: '14px',
            color: '#6c757d',
            width: '24px',
            height: '24px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            borderRadius: '4px'
          }}
          title="Upload documents"
        >
          <input
            type="file"
            id="kbFileUpload"
            multiple
            style={{ display: 'none' }}
            onChange={(e) => onFileUpload(e, analyzeAfterUpload)}
            accept={ALL_FILE_EXTENSIONS}
          />
          <i className="fas fa-plus"></i>
        </label>
      </div>

      {/* Analyze Toggle - Only show when expanded */}
      {showKnowledgeBase && (
        <label 
          onClick={(e) => e.stopPropagation()}
          style={{ 
            display: 'flex', 
            alignItems: 'center', 
            gap: '8px',
            marginBottom: '12px',
            cursor: 'pointer',
            fontSize: '12px',
            color: '#6c757d',
            padding: '6px 8px',
            backgroundColor: analyzeAfterUpload ? '#f0f7ff' : '#f5f5f5',
            borderRadius: '6px',
            border: `1px solid ${analyzeAfterUpload ? '#0066CC' : '#e8eaed'}`,
            transition: 'all 0.2s ease'
          }}
        >
          <input
            type="checkbox"
            checked={analyzeAfterUpload}
            onChange={onToggleAnalyzeAfterUpload}
            style={{ 
              width: '14px', 
              height: '14px',
              accentColor: '#0066CC',
              cursor: 'pointer'
            }}
          />
          <span style={{ 
            color: analyzeAfterUpload ? '#0066CC' : '#6c757d',
            fontWeight: analyzeAfterUpload ? '500' : '400'
          }}>
            Analyze after upload
          </span>
          {analyzeAfterUpload && (
            <i className="fas fa-magic" style={{ fontSize: '10px', color: '#0066CC' }}></i>
          )}
        </label>
      )}

      {/* Drag & Drop Zone - Hidden for cleaner sidebar (drag-drop available in chat area)
      {showKnowledgeBase && (
        <div
          onDragOver={handleDragOver}
          onDragLeave={handleDragLeave}
          onDrop={handleDrop}
          onClick={() => document.getElementById('kbFileUpload')?.click()}
          style={{
            border: `2px dashed ${isDragOver ? '#0066CC' : '#e8eaed'}`,
            borderRadius: '8px',
            padding: '14px 10px',
            marginBottom: '10px',
            textAlign: 'center',
            cursor: 'pointer',
            backgroundColor: isDragOver ? '#f0f7ff' : '#fafafa',
            transition: 'all 0.2s ease'
          }}
        >
          <i className="fas fa-cloud-upload-alt" style={{ 
            fontSize: '20px', 
            color: isDragOver ? '#0066CC' : '#9ca3af',
            marginBottom: '6px',
            display: 'block'
          }}></i>
          <div style={{ fontSize: '11px', color: '#6c757d', fontWeight: '500' }}>
            Drag & drop files
          </div>
          <div style={{ fontSize: '10px', color: '#9ca3af', marginTop: '2px' }}>
            or click to browse
          </div>
        </div>
      )}
      */}

      {/* KB Items List - Scrollable */}
      {showKnowledgeBase && (
        <div style={{ 
          flex: 1, 
          overflowY: 'auto', 
          minHeight: 0,
          maxHeight: '200px',
          marginBottom: '8px'
        }}>
          {kbItems.length === 0 ? (
            <div style={{ 
              fontSize: '12px', 
              color: '#9ca3af', 
              padding: '8px',
              textAlign: 'center' 
            }}>
              No documents yet
            </div>
          ) : (
            kbItems.map(item => (
              <div 
                key={item.id}
                className="kb-item"
                onClick={() => {
                  if (item.hasFile) {
                    window.open(getDocumentViewUrl(item.id), '_blank', 'noopener,noreferrer');
                  }
                }}
                style={{
                  padding: '10px 8px',
                  marginBottom: '4px',
                  borderRadius: '6px',
                  cursor: item.hasFile ? 'pointer' : 'default',
                  display: 'flex',
                  alignItems: 'flex-start',
                  gap: '10px',
                  position: 'relative'
                }}
              >
                <div style={{ 
                  color: item.type === 'pdf' ? '#ef4444' : '#6c757d',
                  fontSize: '18px',
                  marginTop: '2px'
                }}>
                  {item.type === 'pdf' ? (
                    <i className="fas fa-file-pdf"></i>
                  ) : item.type === 'url' ? (
                    <i className="fas fa-link"></i>
                  ) : (
                    <i className="fas fa-file-alt"></i>
                  )}
                </div>
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ 
                    fontSize: '13px',
                    fontWeight: '500',
                    color: '#1a1a2e',
                    overflow: 'hidden', 
                    textOverflow: 'ellipsis', 
                    whiteSpace: 'nowrap',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '6px'
                  }}>
                    <span title={item.name}>{item.name}</span>
                    {item.hasFile && (
                      <a 
                        href={getDocumentViewUrl(item.id)} 
                        target="_blank" 
                        rel="noopener noreferrer"
                        onClick={(e) => e.stopPropagation()}
                        title="View Document"
                        style={{
                          color: '#0066CC',
                          fontSize: '12px',
                          display: 'flex',
                          alignItems: 'center'
                        }}
                      >
                        <i className="fas fa-external-link-alt"></i>
                      </a>
                    )}
                  </div>
                  <div style={{ 
                    fontSize: '11px', 
                    color: item.status === 'indexed' ? '#0066CC' : '#f59e0b',
                    marginTop: '2px'
                  }}>
                    {item.type === 'pdf' ? 'Pdf' : item.type === 'url' ? 'URL' : 'Text'} • {item.status === 'indexed' ? 'Indexed' : 'Indexing...'}
                  </div>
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
                    onClick={(e) => {
                      e.stopPropagation();
                      onDeleteKbItem(item.id);
                    }}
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
                    title="Remove from knowledge base"
                  >
                    <i className="fas fa-trash"></i>
                  </button>
                )}
              </div>
            ))
          )}
        </div>
      )}

      {/* Add URL Source - Always visible when Knowledge Base is expanded */}
      {showKnowledgeBase && (
        <div style={{ flexShrink: 0 }}>
          {showAddUrl ? (
            <div style={{ 
              backgroundColor: 'white', 
              padding: '12px',
              borderRadius: '8px',
              border: '1px solid #e8eaed'
            }}>
              <input
                type="text"
                placeholder="https://confluence..."
                value={newUrl}
                onChange={(e) => onSetNewUrl(e.target.value)}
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
                onKeyDown={(e) => e.key === 'Enter' && !e.shiftKey && onAddUrl()}
                onFocus={(e) => e.target.style.borderColor = '#0066CC'}
                onBlur={(e) => e.target.style.borderColor = '#e8eaed'}
              />
              <div style={{ display: 'flex', gap: '8px', marginTop: '8px' }}>
                <button
                  onClick={() => {
                    onSetShowAddUrl(false);
                    onSetNewUrl('');
                  }}
                  disabled={addingUrl}
                  style={{
                    flex: 1,
                    padding: '8px 16px',
                    backgroundColor: 'white',
                    color: addingUrl ? '#9ca3af' : '#6c757d',
                    border: '1px solid #e8eaed',
                    borderRadius: '6px',
                    fontSize: '13px',
                    cursor: addingUrl ? 'not-allowed' : 'pointer',
                    fontWeight: '500'
                  }}
                >
                  Cancel
                </button>
                <button
                  onClick={onAddUrl}
                  disabled={!newUrl.trim() || addingUrl}
                  style={{
                    flex: 1,
                    padding: '8px 16px',
                    backgroundColor: (!newUrl.trim() || addingUrl) ? '#e8eaed' : '#0066CC',
                    color: (!newUrl.trim() || addingUrl) ? '#9ca3af' : 'white',
                    border: 'none',
                    borderRadius: '6px',
                    fontSize: '13px',
                    cursor: (!newUrl.trim() || addingUrl) ? 'not-allowed' : 'pointer',
                    fontWeight: '500',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '6px'
                  }}
                >
                  {addingUrl ? (
                    <>
                      <div style={{ 
                        width: '12px', 
                        height: '12px', 
                        border: '2px solid #9ca3af', 
                        borderTopColor: 'transparent',
                        borderRadius: '50%',
                        animation: 'spin 1s linear infinite'
                      }} />
                      Adding...
                    </>
                  ) : (
                    'Add'
                  )}
                </button>
              </div>
            </div>
          ) : (
            <button
              onClick={() => onSetShowAddUrl(true)}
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
              <i className="fas fa-link" style={{ fontSize: '14px' }}></i>
              Add URL Source
            </button>
          )}
        </div>
      )}
    </>
  );
};

export default KnowledgeBase;

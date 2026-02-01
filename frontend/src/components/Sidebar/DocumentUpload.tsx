import React, { useState, useRef, useCallback } from 'react';

// File type categories for filtering
export type FileCategory = 'all' | 'documents' | 'images' | 'audio' | 'code';

export interface UploadQueueItem {
  id: string;
  file: File;
  name: string;
  size: number;
  type: 'pdf' | 'text' | 'image' | 'office' | 'audio' | 'video' | 'code';
  status: 'queued' | 'uploading' | 'processing' | 'transcribing' | 'completed' | 'error';
  progress: number;
  errorMessage?: string;
  needsTranscription?: boolean;
}

interface DocumentUploadProps {
  showDocumentUpload: boolean;
  sidebarCollapsed: boolean;
  onToggleDocumentUpload: () => void;
  onExpandSidebar: () => void;
  onUploadComplete: (filename: string, analysis?: any) => void;
  onUploadError: (filename: string, error: string) => void;
  uploadDocument: (file: File) => Promise<any>;
  analyzeDocument?: (file: File, question?: string) => Promise<any>;
  transcribeAudio?: (file: File) => Promise<any>;
}

// File size limits (in bytes)
const MAX_FILE_SIZE = 50 * 1024 * 1024; // 50 MB default
const MAX_AUDIO_SIZE = 100 * 1024 * 1024; // 100 MB for audio/video
const WARNING_SIZE = 10 * 1024 * 1024; // 10 MB warning threshold

// File extensions by category
const FILE_EXTENSIONS = {
  documents: '.pdf,.txt,.md,.doc,.docx,.rtf,.odt',
  spreadsheets: '.xls,.xlsx,.csv,.ods',
  presentations: '.ppt,.pptx,.odp',
  images: '.png,.jpg,.jpeg,.gif,.bmp,.tiff,.tif,.webp,.svg',
  audio: '.mp3,.wav,.m4a,.ogg,.flac,.aac,.wma',
  video: '.mp4,.mov,.avi,.mkv,.webm,.m4v',
  code: '.js,.ts,.jsx,.tsx,.java,.py,.cpp,.c,.h,.cs,.go,.rs,.rb,.php,.sh,.bat,.ps1,.html,.htm,.css,.scss,.json,.xml,.yaml,.yml,.sql,.properties,.conf,.config,.ini,.log',
};

const ALL_EXTENSIONS = Object.values(FILE_EXTENSIONS).join(',');

const DocumentUpload: React.FC<DocumentUploadProps> = ({
  showDocumentUpload,
  sidebarCollapsed,
  onToggleDocumentUpload,
  onExpandSidebar,
  onUploadComplete,
  onUploadError,
  uploadDocument,
  analyzeDocument,
  transcribeAudio
}) => {
  const [isDragging, setIsDragging] = useState(false);
  const [uploadQueue, setUploadQueue] = useState<UploadQueueItem[]>([]);
  const [isProcessing, setIsProcessing] = useState(false);
  const [processImmediately, setProcessImmediately] = useState(true);
  const [selectedCategory, setSelectedCategory] = useState<FileCategory>('all');
  const [showFilters, setShowFilters] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  // Get accepted extensions based on selected category
  const getAcceptedExtensions = (): string => {
    switch (selectedCategory) {
      case 'documents':
        return `${FILE_EXTENSIONS.documents},${FILE_EXTENSIONS.spreadsheets},${FILE_EXTENSIONS.presentations}`;
      case 'images':
        return FILE_EXTENSIONS.images;
      case 'audio':
        return `${FILE_EXTENSIONS.audio},${FILE_EXTENSIONS.video}`;
      case 'code':
        return FILE_EXTENSIONS.code;
      default:
        return ALL_EXTENSIONS;
    }
  };

  const getFileType = (filename: string): UploadQueueItem['type'] => {
    const ext = filename.split('.').pop()?.toLowerCase() || '';
    
    if (ext === 'pdf') return 'pdf';
    if (['png', 'jpg', 'jpeg', 'gif', 'bmp', 'tiff', 'tif', 'webp', 'svg'].includes(ext)) return 'image';
    if (['doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'odt', 'ods', 'odp'].includes(ext)) return 'office';
    if (['mp3', 'wav', 'm4a', 'ogg', 'flac', 'aac', 'wma'].includes(ext)) return 'audio';
    if (['mp4', 'mov', 'avi', 'mkv', 'webm', 'm4v'].includes(ext)) return 'video';
    if (['js', 'ts', 'jsx', 'tsx', 'java', 'py', 'cpp', 'c', 'h', 'cs', 'go', 'rs', 'rb', 'php', 'sh', 'bat', 'ps1', 'html', 'htm', 'css', 'scss'].includes(ext)) return 'code';
    return 'text';
  };

  const isAudioVideo = (type: UploadQueueItem['type']): boolean => {
    return type === 'audio' || type === 'video';
  };

  const getFileIcon = (type: UploadQueueItem['type']) => {
    switch (type) {
      case 'pdf': return 'fa-file-pdf';
      case 'image': return 'fa-file-image';
      case 'office': return 'fa-file-word';
      case 'audio': return 'fa-file-audio';
      case 'video': return 'fa-file-video';
      case 'code': return 'fa-file-code';
      default: return 'fa-file-alt';
    }
  };

  const getFileIconColor = (type: UploadQueueItem['type']) => {
    switch (type) {
      case 'pdf': return '#ef4444';
      case 'image': return '#8b5cf6';
      case 'office': return '#3b82f6';
      case 'audio': return '#f59e0b';
      case 'video': return '#ec4899';
      case 'code': return '#10b981';
      default: return '#6b7280';
    }
  };

  const formatFileSize = (bytes: number): string => {
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
    return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
  };

  const validateFileSize = (file: File): { valid: boolean; warning: boolean; message?: string } => {
    const type = getFileType(file.name);
    const maxSize = isAudioVideo(type) ? MAX_AUDIO_SIZE : MAX_FILE_SIZE;
    
    if (file.size > maxSize) {
      return { 
        valid: false, 
        warning: false, 
        message: `File exceeds ${formatFileSize(maxSize)} limit` 
      };
    }
    
    if (file.size > WARNING_SIZE) {
      return { 
        valid: true, 
        warning: true, 
        message: 'Large file - upload may take longer' 
      };
    }
    
    return { valid: true, warning: false };
  };

  const handleDragOver = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(true);
  }, []);

  const handleDragLeave = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
  }, []);

  const addFilesToQueue = useCallback((files: FileList | File[]) => {
    const newItems: UploadQueueItem[] = [];
    const errors: string[] = [];

    Array.from(files).forEach(file => {
      const validation = validateFileSize(file);
      const fileType = getFileType(file.name);
      
      if (!validation.valid) {
        errors.push(`${file.name}: ${validation.message}`);
        return;
      }

      newItems.push({
        id: `${Date.now()}-${Math.random().toString(36).substr(2, 9)}`,
        file,
        name: file.name,
        size: file.size,
        type: fileType,
        status: 'queued' as const,
        progress: 0,
        errorMessage: validation.warning ? validation.message : undefined,
        needsTranscription: isAudioVideo(fileType)
      });
    });

    if (errors.length > 0) {
      alert(`Some files couldn't be added:\n${errors.join('\n')}`);
    }

    if (newItems.length > 0) {
      setUploadQueue(prev => [...prev, ...newItems]);
    }
  }, []);

  const handleDrop = useCallback((e: React.DragEvent) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);

    const files = e.dataTransfer.files;
    if (files && files.length > 0) {
      addFilesToQueue(files);
    }
  }, [addFilesToQueue]);

  const handleFileSelect = (e: React.ChangeEvent<HTMLInputElement>) => {
    const files = e.target.files;
    if (files && files.length > 0) {
      addFilesToQueue(files);
    }
    if (fileInputRef.current) {
      fileInputRef.current.value = '';
    }
  };

  const removeFromQueue = (id: string) => {
    setUploadQueue(prev => prev.filter(item => item.id !== id));
  };

  const clearCompleted = () => {
    setUploadQueue(prev => prev.filter(item => item.status !== 'completed'));
  };

  const clearAll = () => {
    setUploadQueue([]);
  };

  const processQueue = async () => {
    const queuedItems = uploadQueue.filter(item => item.status === 'queued');
    if (queuedItems.length === 0 || isProcessing) return;

    setIsProcessing(true);

    for (const item of queuedItems) {
      // Update status to uploading
      setUploadQueue(prev => prev.map(q => 
        q.id === item.id ? { ...q, status: 'uploading' as const, progress: 10 } : q
      ));

      try {
        // Check if this is an audio/video file that needs transcription
        if (item.needsTranscription && transcribeAudio) {
          // Update to transcribing status
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, status: 'transcribing' as const, progress: 20 } : q
          ));

          // Transcribe the audio/video file
          const transcription = await transcribeAudio(item.file);
          
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, progress: 70 } : q
          ));

          // Mark as completed
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, status: 'completed' as const, progress: 100 } : q
          ));

          onUploadComplete(item.name, { 
            summary: transcription?.text || 'Transcription completed',
            type: 'transcription',
            ...transcription 
          });
        } else {
          // Regular document upload
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, progress: 30 } : q
          ));

          await uploadDocument(item.file);

          // Update to processing status
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, status: 'processing' as const, progress: 60 } : q
          ));

          // Optionally analyze the document
          let analysis;
          if (processImmediately && analyzeDocument) {
            analysis = await analyzeDocument(item.file);
          }

          // Mark as completed
          setUploadQueue(prev => prev.map(q => 
            q.id === item.id ? { ...q, status: 'completed' as const, progress: 100 } : q
          ));

          onUploadComplete(item.name, analysis);
        }

      } catch (err: any) {
        const errorMsg = err.response?.data?.message || err.message || 'Upload failed';
        setUploadQueue(prev => prev.map(q => 
          q.id === item.id ? { ...q, status: 'error' as const, errorMessage: errorMsg } : q
        ));
        onUploadError(item.name, errorMsg);
      }
    }

    setIsProcessing(false);
  };

  const queuedCount = uploadQueue.filter(item => item.status === 'queued').length;
  const completedCount = uploadQueue.filter(item => item.status === 'completed').length;
  const errorCount = uploadQueue.filter(item => item.status === 'error').length;
  const audioCount = uploadQueue.filter(item => item.needsTranscription && item.status === 'queued').length;
  const totalSize = uploadQueue.filter(item => item.status === 'queued').reduce((sum, item) => sum + item.size, 0);

  // Collapsed view
  if (sidebarCollapsed) {
    return (
      <div 
        onClick={() => { onExpandSidebar(); onToggleDocumentUpload(); }}
        style={{ 
          display: 'flex', 
          justifyContent: 'center', 
          alignItems: 'center',
          padding: '10px 0',
          cursor: 'pointer',
          borderRadius: '8px',
          position: 'relative'
        }}
        className="kb-item"
        title="Document Upload"
      >
        <i className="fas fa-cloud-upload-alt" style={{ color: '#6c757d', fontSize: '18px' }}></i>
        {queuedCount > 0 && (
          <span style={{
            position: 'absolute',
            top: '2px',
            right: '2px',
            backgroundColor: '#0066CC',
            color: 'white',
            borderRadius: '50%',
            width: '16px',
            height: '16px',
            fontSize: '10px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center'
          }}>{queuedCount}</span>
        )}
      </div>
    );
  }

  return (
    <div style={{ marginTop: '16px' }}>
      {/* Header */}
      <div 
        onClick={onToggleDocumentUpload}
        style={{ 
          display: 'flex', 
          justifyContent: 'space-between', 
          alignItems: 'center',
          marginBottom: '12px',
          cursor: 'pointer',
          padding: '4px 0',
          flexShrink: 0
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
          <i className={`fas fa-chevron-${showDocumentUpload ? 'down' : 'right'}`} 
             style={{ color: '#6c757d', fontSize: '10px' }}></i>
          <i className="fas fa-cloud-upload-alt" style={{ color: '#6c757d', fontSize: '12px' }}></i>
          <span style={{
            fontSize: '11px',
            color: '#6c757d',
            fontWeight: '600',
            textTransform: 'uppercase',
            letterSpacing: '0.5px'
          }}>Document Upload</span>
        </div>
        {queuedCount > 0 && (
          <span style={{
            backgroundColor: '#0066CC',
            color: 'white',
            borderRadius: '10px',
            padding: '2px 8px',
            fontSize: '11px',
            fontWeight: '600'
          }}>{queuedCount}</span>
        )}
      </div>

      {showDocumentUpload && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '12px' }}>
          {/* File Type Filter */}
          <div>
            <button
              onClick={() => setShowFilters(!showFilters)}
              style={{
                background: 'none',
                border: 'none',
                fontSize: '11px',
                color: '#6c757d',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                gap: '4px',
                padding: '4px 0'
              }}
            >
              <i className={`fas fa-filter`} style={{ fontSize: '10px' }}></i>
              Filter by type
              <i className={`fas fa-chevron-${showFilters ? 'up' : 'down'}`} style={{ fontSize: '8px', marginLeft: '2px' }}></i>
            </button>
            
            {showFilters && (
              <div style={{ 
                display: 'flex', 
                flexWrap: 'wrap', 
                gap: '6px', 
                marginTop: '8px',
                padding: '8px',
                backgroundColor: '#f9fafb',
                borderRadius: '6px'
              }}>
                {[
                  { id: 'all', label: 'All', icon: 'fa-layer-group' },
                  { id: 'documents', label: 'Docs', icon: 'fa-file-alt' },
                  { id: 'images', label: 'Images', icon: 'fa-image' },
                  { id: 'audio', label: 'Audio/Video', icon: 'fa-microphone' },
                  { id: 'code', label: 'Code', icon: 'fa-code' },
                ].map(cat => (
                  <button
                    key={cat.id}
                    onClick={() => setSelectedCategory(cat.id as FileCategory)}
                    style={{
                      padding: '4px 8px',
                      fontSize: '10px',
                      border: 'none',
                      borderRadius: '4px',
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '4px',
                      backgroundColor: selectedCategory === cat.id ? '#0066CC' : 'white',
                      color: selectedCategory === cat.id ? 'white' : '#6c757d',
                      fontWeight: selectedCategory === cat.id ? '600' : '400'
                    }}
                  >
                    <i className={`fas ${cat.icon}`}></i>
                    {cat.label}
                  </button>
                ))}
              </div>
            )}
          </div>

          {/* Drop Zone */}
          <div
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
            onClick={() => fileInputRef.current?.click()}
            style={{
              border: `2px dashed ${isDragging ? '#0066CC' : '#e8eaed'}`,
              borderRadius: '8px',
              padding: '20px 12px',
              textAlign: 'center',
              cursor: 'pointer',
              backgroundColor: isDragging ? 'rgba(0, 102, 204, 0.05)' : 'white',
              transition: 'all 0.2s ease'
            }}
          >
            <i className="fas fa-cloud-upload-alt" style={{ 
              fontSize: '24px', 
              color: isDragging ? '#0066CC' : '#9ca3af',
              marginBottom: '8px',
              display: 'block'
            }}></i>
            <div style={{ fontSize: '12px', color: '#6c757d', fontWeight: '500' }}>
              {isDragging ? 'Drop files here' : 'Drag & drop files'}
            </div>
            <div style={{ fontSize: '11px', color: '#9ca3af', marginTop: '4px' }}>
              or click to browse
            </div>
            <div style={{ fontSize: '10px', color: '#9ca3af', marginTop: '8px' }}>
              Max: {formatFileSize(MAX_FILE_SIZE)} (docs) / {formatFileSize(MAX_AUDIO_SIZE)} (audio/video)
            </div>
            <input
              ref={fileInputRef}
              type="file"
              multiple
              accept={getAcceptedExtensions()}
              onChange={handleFileSelect}
              style={{ display: 'none' }}
            />
          </div>

          {/* Transcription Notice */}
          {audioCount > 0 && (
            <div style={{
              backgroundColor: '#fef3c7',
              border: '1px solid #f59e0b',
              borderRadius: '6px',
              padding: '8px 10px',
              fontSize: '11px',
              color: '#92400e',
              display: 'flex',
              alignItems: 'center',
              gap: '8px'
            }}>
              <i className="fas fa-microphone"></i>
              <span>{audioCount} audio/video file{audioCount > 1 ? 's' : ''} will be transcribed</span>
            </div>
          )}

          {/* Processing Options */}
          <div style={{ display: 'flex', flexDirection: 'column', gap: '6px' }}>
            <label style={{ 
              display: 'flex', 
              alignItems: 'center', 
              gap: '8px',
              fontSize: '12px',
              color: '#6c757d',
              cursor: 'pointer'
            }}>
              <input
                type="checkbox"
                checked={processImmediately}
                onChange={(e) => setProcessImmediately(e.target.checked)}
                style={{ accentColor: '#0066CC' }}
              />
              Analyze immediately after upload
            </label>
          </div>

          {/* Queue List */}
          {uploadQueue.length > 0 && (
            <div style={{ 
              maxHeight: '200px', 
              overflowY: 'auto',
              borderRadius: '8px',
              border: '1px solid #e8eaed'
            }}>
              {uploadQueue.map(item => (
                <div 
                  key={item.id}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '8px',
                    padding: '8px 10px',
                    borderBottom: '1px solid #f3f4f6',
                    backgroundColor: item.status === 'error' ? '#fef2f2' : 
                                    item.needsTranscription ? '#fffbeb' : 'white'
                  }}
                >
                  <i className={`fas ${getFileIcon(item.type)}`} style={{ 
                    color: getFileIconColor(item.type),
                    fontSize: '14px'
                  }}></i>
                  <div style={{ flex: 1, minWidth: 0 }}>
                    <div style={{ 
                      fontSize: '12px', 
                      fontWeight: '500',
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      whiteSpace: 'nowrap',
                      color: item.status === 'error' ? '#dc2626' : '#1a1a2e',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '4px'
                    }} title={item.name}>
                      {item.name}
                      {item.needsTranscription && item.status === 'queued' && (
                        <i className="fas fa-microphone" style={{ fontSize: '10px', color: '#f59e0b' }} title="Will be transcribed"></i>
                      )}
                    </div>
                    <div style={{ 
                      fontSize: '10px', 
                      color: item.status === 'error' ? '#dc2626' : '#9ca3af',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '6px'
                    }}>
                      {item.status === 'error' 
                        ? item.errorMessage 
                        : item.status === 'transcribing'
                        ? 'Transcribing...'
                        : formatFileSize(item.size)}
                      {item.size > WARNING_SIZE && item.status === 'queued' && (
                        <span style={{ color: '#f59e0b' }}>
                          <i className="fas fa-exclamation-triangle" style={{ fontSize: '9px' }}></i>
                        </span>
                      )}
                    </div>
                    {(item.status === 'uploading' || item.status === 'processing' || item.status === 'transcribing') && (
                      <div style={{ 
                        height: '3px', 
                        backgroundColor: '#e8eaed', 
                        borderRadius: '2px',
                        marginTop: '4px',
                        overflow: 'hidden'
                      }}>
                        <div style={{
                          height: '100%',
                          width: `${item.progress}%`,
                          backgroundColor: item.status === 'transcribing' ? '#f59e0b' : '#0066CC',
                          transition: 'width 0.3s ease'
                        }}></div>
                      </div>
                    )}
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                    {item.status === 'completed' && (
                      <i className="fas fa-check-circle" style={{ color: '#10b981', fontSize: '14px' }}></i>
                    )}
                    {item.status === 'error' && (
                      <i className="fas fa-exclamation-circle" style={{ color: '#dc2626', fontSize: '14px' }}></i>
                    )}
                    {(item.status === 'uploading' || item.status === 'processing' || item.status === 'transcribing') && (
                      <div style={{ 
                        width: '14px', 
                        height: '14px', 
                        border: `2px solid ${item.status === 'transcribing' ? '#f59e0b' : '#0066CC'}`, 
                        borderTopColor: 'transparent',
                        borderRadius: '50%',
                        animation: 'spin 1s linear infinite'
                      }}></div>
                    )}
                    {(item.status === 'queued' || item.status === 'error' || item.status === 'completed') && (
                      <button
                        onClick={(e) => { e.stopPropagation(); removeFromQueue(item.id); }}
                        style={{
                          background: 'none',
                          border: 'none',
                          color: '#9ca3af',
                          cursor: 'pointer',
                          padding: '2px',
                          fontSize: '12px'
                        }}
                        title="Remove"
                      >
                        <i className="fas fa-times"></i>
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}

          {/* Queue Summary */}
          {queuedCount > 0 && (
            <div style={{
              fontSize: '11px',
              color: '#6c757d',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <span>Total: {formatFileSize(totalSize)}</span>
              <button
                onClick={clearAll}
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#dc2626',
                  fontSize: '11px',
                  cursor: 'pointer',
                  padding: '2px 4px'
                }}
              >
                Clear all
              </button>
            </div>
          )}

          {/* Action Buttons */}
          {uploadQueue.length > 0 && (
            <div style={{ display: 'flex', gap: '8px' }}>
              {queuedCount > 0 && (
                <button
                  onClick={processQueue}
                  disabled={isProcessing}
                  style={{
                    flex: 1,
                    padding: '8px 12px',
                    backgroundColor: isProcessing ? '#e8eaed' : '#0066CC',
                    color: isProcessing ? '#9ca3af' : 'white',
                    border: 'none',
                    borderRadius: '6px',
                    fontSize: '12px',
                    fontWeight: '500',
                    cursor: isProcessing ? 'not-allowed' : 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '6px'
                  }}
                >
                  {isProcessing ? (
                    <>
                      <div style={{ 
                        width: '12px', 
                        height: '12px', 
                        border: '2px solid #9ca3af', 
                        borderTopColor: 'transparent',
                        borderRadius: '50%',
                        animation: 'spin 1s linear infinite'
                      }}></div>
                      Processing...
                    </>
                  ) : (
                    <>
                      <i className="fas fa-play"></i>
                      Upload {queuedCount} file{queuedCount > 1 ? 's' : ''}
                    </>
                  )}
                </button>
              )}
              {completedCount > 0 && (
                <button
                  onClick={clearCompleted}
                  style={{
                    padding: '8px 12px',
                    backgroundColor: 'white',
                    color: '#6c757d',
                    border: '1px solid #e8eaed',
                    borderRadius: '6px',
                    fontSize: '12px',
                    fontWeight: '500',
                    cursor: 'pointer'
                  }}
                  title="Clear completed"
                >
                  <i className="fas fa-check-double"></i>
                </button>
              )}
            </div>
          )}

          {/* Status Summary */}
          {uploadQueue.length > 0 && (completedCount > 0 || errorCount > 0) && (
            <div style={{ 
              display: 'flex', 
              gap: '12px', 
              fontSize: '11px',
              color: '#6c757d'
            }}>
              {completedCount > 0 && (
                <span style={{ color: '#10b981' }}>
                  <i className="fas fa-check"></i> {completedCount} completed
                </span>
              )}
              {errorCount > 0 && (
                <span style={{ color: '#dc2626' }}>
                  <i className="fas fa-exclamation-triangle"></i> {errorCount} failed
                </span>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
};

export default DocumentUpload;

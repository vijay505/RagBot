import React, { useState, useEffect, FormEvent } from 'react';
import {
  confluenceApi,
  gitlabApi,
  credentialApi,
  authApi,
  CredentialResponse,
  analyzeDocument,
  transcribeAudio,
  getDocuments,
  deleteDocument,
  getConversations,
  deleteConversationById,
  getConversationUsageById,
  createConversation,
  ConversationDTO,
  MessageDTO,
  DocumentEntry,
  ConversationUsage,
  checkDocumentFile,
  getConversationById,
  getDocumentViewUrl,
  saveConversationMessage
} from '../services/api';
import { useAuth } from '../contexts/AuthContext';
import ProfileModal from '../components/ProfileModal';
import ChatWindow from '../components/Chat/ChatWindow';
import ChatInput from '../components/Chat/ChatInput';
import { Message } from '../types';

import ChatHistory from '../components/Sidebar/ChatHistory';
import KnowledgeBase, { KnowledgeBaseItem, getFileType, isAudioVideoFile } from '../components/Sidebar/KnowledgeBase';
import GitLabRequests, { GitLabRequestItem } from '../components/Sidebar/GitLabRequests';
import DragDropOverlay from '../components/Sidebar/DragDropOverlay';
import TourGuide from '../components/TourGuide';

interface ChatSession {
  conversationId: number; // Database ID - primary identifier
  title: string;
  timestamp: Date;
  messages: Message[];
}

const Home: React.FC = () => {
  // Auth context - get current user for persona-based responses
  const { user } = useAuth();

  // Tour state
  const [runTour, setRunTour] = useState(false);
  const [showTourButton, setShowTourButton] = useState(false);

  // Check if tour should run on first visit
  useEffect(() => {
    const tourCompleted = localStorage.getItem('tour_completed');
    if (!tourCompleted) {
      setRunTour(true);
      setShowTourButton(true); // Don't show button while auto-running or if not taken yet? 
      // User Logic: "once the tour is taken can remove take a tour option"
      // So if not taken, show it.
    } else {
      setShowTourButton(false);
    }
  }, []);

  // Debug: Log when user changes
  React.useEffect(() => {
    if (user) {
      console.log('Home.tsx: User updated -', { username: user.username, role: user.role, displayName: user.displayName });
    }
  }, [user]);

  // Knowledge Base items - start empty, only show actually uploaded documents
  const [kbItems, setKbItems] = useState<KnowledgeBaseItem[]>([]);

  // Computed separate lists for Knowledge Base vs GitLab
  const knowledgeBaseItems = kbItems.filter(item => !item.name.includes('gitlab.com') && !item.name.includes('gitlab.otxlab.net'));
  const gitLabItems: GitLabRequestItem[] = kbItems
    .filter(item => item.name.includes('gitlab.com') || item.name.includes('gitlab.otxlab.net'))
    .map(item => {
      const url = item.name;
      let displayName = item.name;
      
      // Extract MR number: .../merge_requests/123
      const mrMatch = url.match(/merge_requests\/(\d+)/);
      if (mrMatch) {
        // Extract project name from URL: .../project/-/merge_requests/123
        const projectMatch = url.match(/([^/]+)\/-\/merge_requests/);
        const projectName = projectMatch ? projectMatch[1] : '';
        displayName = projectName ? `${projectName} MR #${mrMatch[1]}` : `MR #${mrMatch[1]}`;
      } else {
        // Extract commit hash: .../commit/abc123
        const commitMatch = url.match(/commit\/([a-f0-9]+)/i);
        if (commitMatch) {
          const projectMatch = url.match(/([^/]+)\/-\/commit/);
          const projectName = projectMatch ? projectMatch[1] : '';
          const shortHash = commitMatch[1].substring(0, 7);
          displayName = projectName ? `${projectName} ${shortHash}` : shortHash;
        }
      }
      
      return {
        id: item.id,
        name: displayName,
        url: url,
        status: item.status,
        type: url.includes('merge_requests') ? 'merge_request' as const : 'commit' as const
      };
    });

  // Chat state
  const [messages, setMessages] = useState<Message[]>([]);
  const [inputQuestion, setInputQuestion] = useState<string>('');
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string>('');
  const [selectedModel, setSelectedModel] = useState<string>('');
  const [availableModels, setAvailableModels] = useState<string[]>([]);
  const [modelsLoading, setModelsLoading] = useState<boolean>(false);

  // Chat history - using conversationId as primary identifier
  const [chatSessions, setChatSessions] = useState<ChatSession[]>([]);
  const [currentConversationId, setCurrentConversationId] = useState<number | null>(null);
  const [showChatHistory, setShowChatHistory] = useState<boolean>(false);

  // Sidebar state
  const [showAddUrl, setShowAddUrl] = useState<boolean>(false);
  const [newUrl, setNewUrl] = useState<string>('');

  const [addingUrl, setAddingUrl] = useState<boolean>(false);
  const [showKnowledgeBase, setShowKnowledgeBase] = useState<boolean>(true);

  // GitLab Tab State
  const [showGitLabRequests, setShowGitLabRequests] = useState<boolean>(true);
  const [showAddGitLab, setShowAddGitLab] = useState<boolean>(false);
  const [newGitLabUrl, setNewGitLabUrl] = useState<string>('');
  const [addingGitLab, setAddingGitLab] = useState<boolean>(false);

  // Analyze after upload toggle - when ON, uploaded files are analyzed and summary shown in chat
  const [analyzeAfterUpload, setAnalyzeAfterUpload] = useState<boolean>(true);

  const [sidebarCollapsed, setSidebarCollapsed] = useState<boolean>(false);
  // Hydration guard to avoid overwriting localStorage before initial load
  const [hydrated, setHydrated] = useState<boolean>(false);

  // Profile modal state
  const [showProfileModal, setShowProfileModal] = useState<boolean>(false);

  // Drag and drop state
  const [isDragging, setIsDragging] = useState<boolean>(false);

  // Conversation usage/limits (similar to ChatGPT/Claude)
  const [conversationUsage, setConversationUsage] = useState<ConversationUsage | null>(null);

  // Saved credentials
  const [savedCredentials, setSavedCredentials] = useState<CredentialResponse[]>([]);
  const [confluencePat, setConfluencePat] = useState<string>('');

  // Function to load credentials (can be called multiple times)
  const loadCredentials = async () => {
    try {
      const creds = await credentialApi.getByProvider('CONFLUENCE');
      console.log('Loaded Confluence credentials:', creds.length, 'credentials found');
      setSavedCredentials(creds);

      if (creds.length > 0) {
        console.log('First credential:', {
          id: creds[0].id,
          label: creds[0].label,
          hasToken: !!creds[0].maskedToken
        });
      } else {
        console.log('No Confluence credentials found. User should add PAT in Profile Settings.');
      }
    } catch (err: any) {
      console.error('Failed to load credentials:', err.message);
    }
  };

  // Fetch available models on mount
  useEffect(() => {
    const fetchModels = async () => {
      setModelsLoading(true);
      try {
        const models = await confluenceApi.getAvailableModels();
        setAvailableModels(models);
      } catch (err) {
        console.error('Failed to fetch models:', err);
      } finally {
        setModelsLoading(false);
      }
    };

    fetchModels();
  }, []);

  // Load saved credentials, persisted state (sessions, kb, live chat) on mount
  useEffect(() => {
    loadCredentials();

    // Fetch documents from backend
    const fetchDocuments = async () => {
      try {
        const docs = await getDocuments();

        // Map documents to KB items and check for file availability in parallel
        const itemsPromises = docs.map(async (doc: DocumentEntry, index: number) => {
          // Determine type from contentType or filename extension
          const isPdf = (doc.contentType && doc.contentType.toLowerCase().includes('pdf')) ||
            (doc.filename && doc.filename.toLowerCase().endsWith('.pdf'));
          const isImage = (doc.contentType && doc.contentType.toLowerCase().includes('image')) ||
            (doc.filename && /\.(png|jpg|jpeg|gif|bmp|tiff|tif)$/i.test(doc.filename));

          let hasFile = false;
          if (doc.id && (isPdf || isImage)) {
            try {
              const status = await checkDocumentFile(doc.id);
              hasFile = status.hasFile;
            } catch (e) {
              console.warn(`Failed to check file status for doc ${doc.id}`, e);
            }
          }

          return {
            id: doc.id ? doc.id.toString() : `doc-${index}`,
            name: doc.filename,
            type: isPdf ? 'pdf' : (isImage ? 'image' : 'text'),
            status: 'indexed',
            hasFile: hasFile
          } as KnowledgeBaseItem;
        });

        const backendItems = await Promise.all(itemsPromises);
        
        // Restore GitLab items from localStorage (they are not stored in backend documents)
        const savedKbItemsJson = localStorage.getItem('kbItems');
        let gitlabItems: KnowledgeBaseItem[] = [];
        if (savedKbItemsJson) {
          try {
            const savedItems: KnowledgeBaseItem[] = JSON.parse(savedKbItemsJson);
            // Filter to only keep GitLab URLs (not backend documents)
            gitlabItems = savedItems.filter(item => 
              item.name.includes('gitlab.com') || item.name.includes('gitlab.otxlab.net')
            );
            console.log('Restored', gitlabItems.length, 'GitLab items from localStorage');
          } catch (e) {
            console.warn('Failed to parse saved KB items:', e);
          }
        }
        
        // Merge backend documents with GitLab items
        setKbItems([...backendItems, ...gitlabItems]);
        console.log('Loaded', backendItems.length, 'KB items from backend +', gitlabItems.length, 'GitLab items');
      } catch (err) {
        console.error('Failed to fetch documents:', err);
      }
    };
    fetchDocuments();

    // Restore conversationId from localStorage
    const savedConversationId = localStorage.getItem('currentConversationId');
    if (savedConversationId) {
      setCurrentConversationId(parseInt(savedConversationId, 10));
      console.log('Restored conversation ID from localStorage:', savedConversationId);
    }

    // Mark hydrated after attempting loads
    setHydrated(true);
  }, []);

  // Helper function to restore metadata for messages from localStorage
  const restoreMessageMetadata = (msgs: Message[], convId: number): Message[] => {
    try {
      const savedMetadataJson = localStorage.getItem(`msgMetadata_${convId}`);
      if (!savedMetadataJson) return msgs;
      
      const metadataMap: Record<number, { type?: string; url?: string; mrNumber?: string }> = JSON.parse(savedMetadataJson);
      
      return msgs.map((msg, index) => {
        if (metadataMap[index]) {
          return { ...msg, metadata: metadataMap[index] as Message['metadata'] };
        }
        return msg;
      });
    } catch (e) {
      console.warn('Failed to restore message metadata:', e);
      return msgs;
    }
  };

  // Load conversation history from backend when user is available
  // This runs after initial mount and whenever user changes
  useEffect(() => {
    if (!hydrated) return;

    const loadConversations = async () => {
      try {
        const currentUsername = user?.username || 'admin';
        const convs = await getConversations(currentUsername);
        console.log('Raw conversations from backend:', convs);

        const sessions: ChatSession[] = convs.map((c: ConversationDTO) => ({
          conversationId: c.id,
          title: c.messages.length > 0 ? c.messages[0].content.substring(0, 30) + '...' : 'New Chat',
          timestamp: new Date(c.lastActivity),
          messages: c.messages.map((m: MessageDTO) => ({
            role: m.role as 'user' | 'assistant',
            content: m.content
          }))
        }));
        setChatSessions(sessions);
        console.log('Loaded', sessions.length, 'chat sessions from backend');

        // Get the conversationId to restore
        const savedConvId = currentConversationId || parseInt(localStorage.getItem('currentConversationId') || '0', 10);

        if (savedConvId) {
          const activeSession = sessions.find(s => s.conversationId === savedConvId);
          if (activeSession) {
            // Restore metadata from localStorage
            const messagesWithMetadata = restoreMessageMetadata(activeSession.messages, savedConvId);
            setMessages(messagesWithMetadata);
            setCurrentConversationId(activeSession.conversationId);
            console.log('Restored', messagesWithMetadata.length, 'messages for conversationId:', savedConvId);
          } else {
            console.log('ConversationId not found in list, attempting direct fetch:', savedConvId);
            try {
              const directSession = await getConversationById(savedConvId);
              if (directSession && directSession.messages) {
                const restoredMessages = directSession.messages.map((m: MessageDTO) => ({
                  role: m.role as 'user' | 'assistant',
                  content: m.content
                }));
                // Restore metadata from localStorage
                const messagesWithMetadata = restoreMessageMetadata(restoredMessages, savedConvId);
                setMessages(messagesWithMetadata);
                setCurrentConversationId(directSession.id);

                // Also add to sessions list if not present
                const newSessionEntry: ChatSession = {
                  conversationId: directSession.id,
                  title: directSession.messages.length > 0 ? directSession.messages[0].content.substring(0, 30) + '...' : 'New Chat',
                  timestamp: new Date(directSession.lastActivity),
                  messages: messagesWithMetadata
                };
                setChatSessions(prev => [newSessionEntry, ...prev.filter(s => s.conversationId !== directSession.id)]);
              }
            } catch (directErr) {
              console.log('Direct fetch failed for conversationId:', savedConvId, '- clearing invalid ID');
              // Clear invalid conversationId from localStorage to stop repeated 404 errors
              localStorage.removeItem('currentConversationId');
              setCurrentConversationId(null);
              // Load most recent session instead
              if (sessions.length > 0) {
                const mostRecent = sessions[0];
                const messagesWithMetadata = restoreMessageMetadata(mostRecent.messages, mostRecent.conversationId);
                setMessages(messagesWithMetadata);
                setCurrentConversationId(mostRecent.conversationId);
                localStorage.setItem('currentConversationId', mostRecent.conversationId.toString());
              }
            }
          }
        } else if (sessions.length > 0) {
          // Load the most recent session if none selected
          const mostRecent = sessions[0];
          // Restore metadata from localStorage
          const messagesWithMetadata = restoreMessageMetadata(mostRecent.messages, mostRecent.conversationId);
          setMessages(messagesWithMetadata);
          setCurrentConversationId(mostRecent.conversationId);
          localStorage.setItem('currentConversationId', mostRecent.conversationId.toString());
          console.log('Loaded most recent conversation from database:', mostRecent.conversationId);
        }
      } catch (err) {
        console.error('Failed to load conversations:', err);
      }
    };

    loadConversations();
  }, [user?.username, hydrated]);

  // Fetch conversation usage when conversationId or messages change
  useEffect(() => {
    const fetchUsage = async () => {
      try {
        if (currentConversationId) {
          const usage = await getConversationUsageById(currentConversationId);
          setConversationUsage(usage);
          console.log('Conversation usage:', usage);
        }
      } catch (err) {
        console.error('Failed to fetch conversation usage:', err);
      }
    };
    fetchUsage();
  }, [currentConversationId, messages.length]);

  // Persist knowledge base items whenever they change
  useEffect(() => {
    if (!hydrated) return;
    localStorage.setItem('kbItems', JSON.stringify(kbItems));
  }, [kbItems]);

  // Persist current conversationId to localStorage
  useEffect(() => {
    if (!hydrated) return;
    if (currentConversationId) {
      localStorage.setItem('currentConversationId', currentConversationId.toString());
    } else {
      localStorage.removeItem('currentConversationId');
    }
  }, [currentConversationId, hydrated]);

  // Persist message metadata (for GitLab reviews) when messages change
  // This is needed because the backend doesn't store metadata
  useEffect(() => {
    if (!hydrated || !currentConversationId) return;
    
    // Extract metadata for messages that have it (GitLab reviews)
    const metadataMap: Record<number, { type?: string; url?: string; mrNumber?: string }> = {};
    messages.forEach((msg, index) => {
      if (msg.metadata) {
        metadataMap[index] = msg.metadata;
      }
    });
    
    // Only save if there's metadata to preserve
    if (Object.keys(metadataMap).length > 0) {
      localStorage.setItem(`msgMetadata_${currentConversationId}`, JSON.stringify(metadataMap));
    }
  }, [messages, currentConversationId, hydrated]);

  const handleAskQuestion = async (e?: FormEvent<HTMLFormElement>): Promise<void> => {
    if (e) e.preventDefault();
    if (!inputQuestion.trim()) return;

    const userMessageContent = inputQuestion;
    const newUserMessage: Message = { role: 'user', content: userMessageContent };

    // Use functional update to ensure we don't lose messages
    setMessages(prev => [...prev, newUserMessage]);

    setInputQuestion('');
    setLoading(true);
    setError('');

    const username = user?.username || 'admin';

    try {
      console.log('Calling ask API with:', userMessageContent, 'username:', username, 'conversationId:', currentConversationId);

      // Use conversationId-based API
      const response = await confluenceApi.ask(userMessageContent, username, currentConversationId);
      console.log('Got response:', response);

      const assistantMessage: Message = { role: 'assistant', content: response.answer };

      // Use functional update
      setMessages(prev => [...prev, assistantMessage]);

      // Update conversationId from response (backend creates new one if null)
      const returnedConvId = response.conversationId;
      setCurrentConversationId(returnedConvId);
      localStorage.setItem('currentConversationId', returnedConvId.toString());

      // Update chat sessions list
      setChatSessions(prev => {
        const existingSession = prev.find(s => s.conversationId === returnedConvId);

        if (!existingSession) {
          // New chat session
          const newSession: ChatSession = {
            conversationId: returnedConvId,
            title: userMessageContent.substring(0, 40) + (userMessageContent.length > 40 ? '...' : ''),
            timestamp: new Date(),
            messages: [...messages, newUserMessage, assistantMessage] // Use messages from closure here is OK as it's the first turn, or better yet, fetch from backend if needed
          };
          // Actually, better to just update with the messages we know
          return [newSession, ...prev];
        } else {
          // Update existing session
          return prev.map(session =>
            session.conversationId === returnedConvId
              ? { ...session, messages: [...session.messages, newUserMessage, assistantMessage], timestamp: new Date() }
              : session
          );
        }
      });
    } catch (err: any) {
      const errorMsg = err.response?.data?.message || err.response?.data?.error ||
        (typeof err.response?.data === 'string' ? err.response?.data : null) || err.message || 'Unknown error';
      setError('Failed to get answer: ' + errorMsg);
      const errorMessage: Message = { role: 'assistant', content: 'Sorry, I encountered an error. Please try again.' };
      setMessages(prev => [...prev, errorMessage]);
    } finally {
      setLoading(false);
    }
  };

  const processFile = async (file: File) => {
    if (file) {
      try {
        setLoading(true);

        const username = user?.username || 'admin';

        // Create a new conversation if we don't have one
        let convId = currentConversationId;
        if (!convId) {
          const newConv = await createConversation(username);
          convId = newConv.conversationId;
          setCurrentConversationId(convId);
          localStorage.setItem('currentConversationId', convId.toString());
        }

        const userMsg: Message = { role: 'user', content: `📎 Uploaded: ${file.name}` };
        setMessages(prev => [...prev, userMsg]);

        // Construct context from user profile
        let contextPrompt = '';
        if (user) {
          if (user.role) {
            contextPrompt += `My role is ${user.role}. `;
          }
          if (user.customPersona) {
            contextPrompt += `Please answer as per this persona: ${user.customPersona}. `;
          }
        }

        // Analyze document to get summary (pass username for role-based persona)
        const analysis = await analyzeDocument(file, contextPrompt, undefined, user?.username);

        // Also upload to knowledge base for RAG
        await confluenceApi.uploadDocument(file);

        // Build summary message
        // If the summary already contains markdown headers (like ## Executive Summary), use it directly
        let summaryContent = '';

        // Check if the summary seems to be already formatted (starts with a header, or has multiple headers)
        // This prevents double labeling like "**Executive Summary:** ## Executive Summary"
        // We check for:
        // 1. Starts with a markdown header (#)
        // 2. Contains "## Executive Summary" explicitly
        // 3. Starts with a bold line that looks like a header
        const isFormatted = /^\s*#/m.test(analysis.summary) ||
          analysis.summary.includes('## Executive Summary') ||
          /^\s*\*\*[^*]+\*\*\s*(\n|$)/.test(analysis.summary);

        if (isFormatted) {
          summaryContent = `📄 **${file.name}**\n\n${analysis.summary}`;
        } else {
          summaryContent = `📄 **${file.name}**\n\n**Executive Summary:** ${analysis.summary}\n\n`;
          if (analysis.keyPoints && analysis.keyPoints.length > 0) {
            summaryContent += `**Key Points:**\n`;
            analysis.keyPoints.forEach(point => {
              summaryContent += `- ${point}\n`;
            });
          }
        }

        const assistantMsg: Message = { role: 'assistant', content: summaryContent };
        setMessages(prev => [...prev, assistantMsg]);

        // Determine if this file type supports viewing
        const isPdfFile = file.name.toLowerCase().endsWith('.pdf');
        const isImageFile = /\.(png|jpg|jpeg|gif|bmp|tiff|tif|webp)$/i.test(file.name);

        // Create temp KB item first with a temporary ID
        const tempId = Date.now().toString();
        const newItem: KnowledgeBaseItem = {
          id: tempId,
          name: file.name,
          type: isPdfFile
            ? 'pdf'
            : isImageFile
              ? 'image'
              : 'text',
          status: 'indexed',
          hasFile: isPdfFile || isImageFile
        };
        setKbItems(prev => [...prev, newItem]);

        // Refresh document list to get the real database ID
        try {
          const docs = await getDocuments();
          const uploadedDoc = docs.find(d => d.filename === file.name);
          if (uploadedDoc && uploadedDoc.id) {
            const realId = uploadedDoc.id.toString();
            setKbItems(prev => prev.map(item =>
              item.id === tempId ? { ...item, id: realId } : item
            ));
          }
        } catch (e) {
          console.warn('Failed to refresh document list after upload:', e);
        }
      } catch (err: any) {
        const errorText = err.response?.data?.message || err.response?.data?.error ||
          (typeof err.response?.data === 'string' ? err.response?.data : null) || err.message || 'Unknown error';
        setError('Failed to upload file: ' + errorText);
        const errorMessage: Message = { role: 'assistant', content: 'Sorry, failed to upload the document. Please try again.' };
        setMessages(prev => [...prev, errorMessage]);
      } finally {
        setLoading(false);
      }
    }
  };

  const handleDragOver = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(true);
  };

  const handleDragLeave = (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(false);
  };

  const handleDrop = async (e: React.DragEvent) => {
    e.preventDefault();
    setIsDragging(false);

    const files = e.dataTransfer.files;
    if (files && files.length > 0) {
      await processFile(files[0]);
    }
  };

  const handleAttachment = () => {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.pdf,.txt,.doc,.docx,.md,.png,.jpg,.jpeg,.gif,.bmp,.tiff,.tif,.xls,.xlsx,.ppt,.pptx,.log,.csv,.json,.xml,.yaml,.yml,.sql,.properties,.conf,.config,.ini,.js,.ts,.java,.py,.cpp,.c,.h,.cs,.go,.rs,.rb,.php,.sh,.bat,.ps1,.html,.htm,.rtf';
    input.onchange = async (e: any) => {
      const file = e.target?.files?.[0];
      if (file) {
        await processFile(file);
      }
    };
    input.click();
  };

  const handleVoiceInput = () => {
    // Check if browser supports speech recognition
    const SpeechRecognition = (window as any).SpeechRecognition || (window as any).webkitSpeechRecognition;

    if (!SpeechRecognition) {
      alert('Speech recognition is not supported in your browser. Please use Chrome, Edge, or Safari.');
      return;
    }

    const recognition = new SpeechRecognition();
    recognition.lang = 'en-US';
    recognition.continuous = false;
    recognition.interimResults = false;

    recognition.onstart = () => {
      setLoading(true);
      setError('🎤 Listening...');
    };

    recognition.onresult = (event: any) => {
      const transcript = event.results[0][0].transcript;
      setInputQuestion(transcript);
      setError('');
    };

    recognition.onerror = (event: any) => {
      setError('Voice input error: ' + event.error);
      setLoading(false);
    };

    recognition.onend = () => {
      setLoading(false);
      setError('');
    };

    recognition.start();
  };

  /**
   * Dedicated Handler for Adding GitLab MR Reviews
   * This is separate from handleAddUrl to keep concerns clean
   */
  const handleAddGitLabRequest = async () => {
    if (!newGitLabUrl.trim()) return;

    const url = newGitLabUrl.trim();

    // 1. Validation: Must be a GitLab URL
    if (!url.includes('gitlab.otxlab.net') && !url.includes('gitlab.com')) {
      alert('Invalid URL. Please provide a valid GitLab URL (gitlab.otxlab.net or gitlab.com).');
      return;
    }

    setAddingGitLab(true);
    setLoading(true);
    setError('');

    // Add optimistic user message
    const userMsg: Message = { role: 'user', content: `🔍 Reviewing: ${url}` };
    setMessages(prev => [...prev, userMsg]);

    // Create optimistic UI item in KB
    const newItem: KnowledgeBaseItem = {
      id: Date.now().toString(),
      name: url,
      type: 'url',
      status: 'indexing'
    };

    setKbItems(prev => [...prev, newItem]);
    setNewGitLabUrl('');
    setShowAddGitLab(false);

    try {
      const isGitLabMR = url.includes('/-/merge_requests/');
      const isGitLabCommit = url.includes('/-/commit/');

      if (!isGitLabMR && !isGitLabCommit) {
        alert('Only Merge Requests and Commits are supported for Review.');
        setAddingGitLab(false);
        setLoading(false);
        return;
      }

      // Prepare Credentials
      const storedPat = localStorage.getItem('gitlab_pat') || '';
      const storedUsername = localStorage.getItem('gitlab_username') || user?.username || 'admin';

      // API Call - Now passing conversationId
      let response;
      if (isGitLabMR) {
        response = await gitlabApi.reviewMergeRequest(url, storedPat || 'default', storedUsername, currentConversationId);
      } else {
        response = await gitlabApi.reviewCommit(url, storedPat || 'default', storedUsername, currentConversationId);
      }

      console.log('GitLab API Response:', response);

      // Generate Assistant Message
      const mrNumber = extractMrNumber(url);
      const summaryMsg: Message = {
        role: 'assistant',
        content: `### ${isGitLabMR ? 'Merge Request' : 'Commit'} Review\n\n${response.review || 'Review completed.'}`,
        metadata: { type: 'gitlab-review', url, mrNumber }
      };

      // Use functional update to ensure it appears in real-time
      setMessages(prev => [...prev, summaryMsg]);

      // Update conversationId from response
      const returnedConvId = response.conversationId;
      if (returnedConvId) {
        setCurrentConversationId(returnedConvId);
        localStorage.setItem('currentConversationId', returnedConvId.toString());
      }

      // Update chat sessions list immediately
      const convId = returnedConvId || currentConversationId;
      if (convId) {
        setChatSessions(prev => {
          const existing = prev.find(s => s.conversationId === convId);
          if (!existing) {
            return [{
              conversationId: convId,
              title: `Review: ${url.split('/').pop()}`,
              timestamp: new Date(),
              messages: [userMsg, summaryMsg]
            }, ...prev];
          } else {
            return prev.map(s => s.conversationId === convId ? {
              ...s,
              messages: [...s.messages, userMsg, summaryMsg],
              timestamp: new Date()
            } : s);
          }
        });
      }

      // Update Item Status
      setKbItems(prev => prev.map(item =>
        item.id === newItem.id ? { ...item, status: 'indexed' } : item
      ));

    } catch (e: any) {
      console.error('GitLab Review Failed:', e);
      let errorMsg = 'Failed to analyze GitLab URL';
      if (e.response?.data?.message) errorMsg += `: ${e.response.data.message}`;

      setError(errorMsg);
      setKbItems(prev => prev.filter(item => item.id !== newItem.id));
      setMessages(prev => [...prev, { role: 'assistant', content: `❌ Error: ${errorMsg}` }]);
    } finally {
      setAddingGitLab(false);
      setLoading(false);
    }
  };

  const handlePostToGitLab = async (url: string, content: string) => {
    try {
      const storedPat = localStorage.getItem('gitlab_pat') || 'default';
      const username = localStorage.getItem('gitlab_username') || user?.username || 'admin';
      await gitlabApi.postComment(url, storedPat, content, username);
      console.log('Successfully posted comment to GitLab');
    } catch (err: any) {
      console.error('Failed to post comment to GitLab:', err);
      throw err; // Re-throw so ChatWindow can show error state
    }
  };

  const extractMrNumber = (url: string): string | undefined => {
    const mrMatch = url.match(/\/merge_requests\/(\d+)/);
    if (mrMatch) return mrMatch[1];
    const commitMatch = url.match(/\/commit\/([a-f0-9]+)/);
    if (commitMatch) return commitMatch[1].substring(0, 8);
    return undefined;
  };

  const handleRephrase = async (msg: Message) => {
    if (!msg.content || !msg.metadata?.url) return;

    setLoading(true);
    try {
      const username = localStorage.getItem('gitlab_username') || user?.username || 'admin';
      const response = await gitlabApi.rephrase(msg.content, username);

      if (response && response.rephrased) {
        const rephrasedMsg: Message = {
          role: 'assistant',
          content: response.rephrased,
          metadata: {
            type: 'gitlab-rephrased',
            url: msg.metadata.url,
            mrNumber: msg.metadata.mrNumber
          }
        };

        setMessages(prev => [...prev, rephrasedMsg]);

        // Persist to conversation history
        if (currentConversationId) {
          saveConversationMessage(currentConversationId, rephrasedMsg.role, rephrasedMsg.content).catch(console.warn);
        }
      }
    } catch (err) {
      console.error('Rephrase failed:', err);
      setMessages(prev => [...prev, { role: 'assistant', content: '❌ Failed to rephrase the review. Please try again.' }]);
    } finally {
      setLoading(false);
    }
  };

  const handleAddUrl = async () => {
    if (!newUrl.trim()) return;

    setAddingUrl(true);
    setError('');

    // Check if it's a GitLab URL
    const isGitLab = newUrl.includes('gitlab');
    const isGitLabMR = isGitLab && newUrl.includes('/-/merge_requests/');
    const isGitLabCommit = isGitLab && newUrl.includes('/-/commit/');
    const providerName = isGitLab ? 'GitLab' : 'Confluence';

    const newItem: KnowledgeBaseItem = {
      id: Date.now().toString(), // Temporary ID, will be replaced on refresh
      name: newUrl.length > 30 ? newUrl.substring(0, 27) + '...' : newUrl,
      type: 'url',
      status: 'indexing'
    };

    try {
      // Add item to list immediately
      setKbItems(prev => [...prev, newItem]);

      // Get PAT - try localStorage first, then fetch from backend
      const patKey = isGitLab ? 'gitlab_pat' : 'confluence_pat';
      const usernameKey = isGitLab ? 'gitlab_username' : 'confluence_username';

      let storedPat = localStorage.getItem(patKey);
      let storedUsername = localStorage.getItem(usernameKey) || user?.username || 'admin';

      console.log(`=== ${providerName.toUpperCase()} REQUEST DEBUG ===`);
      console.log('storedPat from localStorage:', storedPat ? 'EXISTS' : 'NULL');
      console.log('storedUsername:', storedUsername);

      // If no PAT in localStorage, try to fetch from backend (only for Confluence for now as Profile doesn't have gitlabPat field yet)
      if (!storedPat && storedUsername && !isGitLab) {
        console.log('No PAT in localStorage, fetching from backend for user:', storedUsername);
        try {
          const profile = await authApi.getProfile(storedUsername);
          if (profile && profile.confluencePat) {
            storedPat = profile.confluencePat;
            // Save to localStorage for future use
            localStorage.setItem('confluence_pat', storedPat);
            localStorage.setItem('confluence_username', storedUsername);
            console.log('Successfully fetched PAT from backend and saved to localStorage');
          }
        } catch (profileErr) {
          console.error('Failed to fetch profile from backend:', profileErr);
        }
      }

      // For GitLab, try to fetch from credentials API if not in localStorage
      if (!storedPat && isGitLab) {
        try {
          const creds = await credentialApi.getByProvider('GITLAB');
          if (creds.length > 0) {
            // If we have a credential, we can try to use it. 
            // However, the backend loadPage expects the token in the body.
            // If we send "credential" as token, the backend might handle it (if we implemented that logic).
            // Based on GitLabDocumentLoader.java, it supports "credential" or "credential:<id>".
            storedPat = "credential";
            console.log('Found GitLab credential in backend, using "credential" placeholder');
          }
        } catch (e) {
          console.error('Failed to check GitLab credentials:', e);
        }
      }

      if (!storedPat) {
        console.error(`NO ${providerName} PAT FOUND!`);
        setError(`No ${providerName} PAT found. Please go to Settings (gear icon) and save your ${providerName} Personal Access Token.`);
        setKbItems(prev => prev.filter(item => item.id !== newItem.id));
        return;
      }

      console.log(`Calling ${isGitLabMR ? 'reviewMergeRequest' : isGitLabCommit ? 'reviewCommit' : 'loadPage'} API with PAT for ${providerName}`);

      let response;
      if (isGitLab) {
        if (isGitLabMR) {
          // Use AI Code Review for Merge Requests
          const mrResponse = await gitlabApi.reviewMergeRequest(newUrl, storedPat, storedUsername);
          // Convert MR review response to match ConfluenceLoadResponse format
          response = {
            status: mrResponse.status,
            message: mrResponse.message || '',
            summary: mrResponse.review || mrResponse.message
          };
        } else if (isGitLabCommit) {
          // Use AI Code Review for Commits
          const commitResponse = await gitlabApi.reviewCommit(newUrl, storedPat, storedUsername);
          response = {
            status: commitResponse.status,
            message: commitResponse.message || '',
            summary: commitResponse.review || commitResponse.message
          };
        } else {
          response = await gitlabApi.loadPage(newUrl, storedPat, storedUsername);
        }
      } else {
        response = await confluenceApi.loadPage(newUrl, storedPat, storedUsername);
      }
      console.log('API response:', response);

      // Update status to indexed on success
      setKbItems(prev => prev.map(item =>
        item.id === newItem.id ? { ...item, status: 'indexed' } : item
      ));

      // Close form and reset on success
      setShowAddUrl(false);
      setNewUrl('');

      // Display the summary returned from backend
      if (response.summary) {
        const isError = response.status === 'error';
        const summaryTitle = isError
          ? '**Error Processing Request**'
          : isGitLabMR
            ? '**GitLab Merge Request Code Review**'
            : isGitLabCommit
              ? '**GitLab Commit Code Review**'
              : `**${providerName} Page Indexed**`;

        const summaryFooter = isError
          ? '_Please check the logs or try again._'
          : `_You can now ask detailed questions about this page._`;

        const mrNumber = extractMrNumber(newUrl);
        const isGitLabContent = isGitLabMR || isGitLabCommit;
        const summaryMsg: Message = {
          role: 'assistant',
          content: `${summaryTitle}\n\n${response.summary}\n\n${summaryFooter}`,
          metadata: isGitLabContent 
            ? { type: 'gitlab-review', url: newUrl, mrNumber } 
            : { type: 'confluence', url: newUrl }
        };
        // Append summary to messages using functional update
        setMessages(prev => [...prev, summaryMsg]);

        // Create a conversation if we don't have one
        let convId = currentConversationId;
        if (!convId) {
          try {
            const newConv = await createConversation(user?.username);
            convId = newConv.conversationId;
            setCurrentConversationId(convId);
            localStorage.setItem('currentConversationId', convId.toString());
          } catch (e) {
            console.error('Failed to create conversation for URL indexing:', e);
            convId = 0; // Fallback
          }
        }

        // Persist the summary message to the database
        if (convId) {
          try {
            await saveConversationMessage(convId, summaryMsg.role, summaryMsg.content);
            console.log('Saved summary message to conversation:', convId);
          } catch (e) {
            console.warn('Failed to persist summary message:', e);
          }
        }

        const existingSession = chatSessions.find(s => s.conversationId === convId);
        if (!existingSession && convId) {
          const newSession: ChatSession = {
            conversationId: convId,
            title: `Indexed: ${newUrl.substring(0, 40)}${newUrl.length > 40 ? '...' : ''}`,
            timestamp: new Date(),
            messages: [...messages, summaryMsg]
          };
          setChatSessions(prev => [newSession, ...prev.filter(s => s.conversationId !== convId)]);
        } else if (existingSession) {
          setChatSessions(prev => prev.map(session =>
            session.conversationId === convId
              ? { ...session, messages: [...session.messages, summaryMsg], timestamp: new Date() }
              : session
          ));
        }

        // Refresh document list to get the real ID
        const docs = await getDocuments();
        // Try to find the document we just added (by filename/url)
        // Note: For URLs, the filename might be the URL itself or derived from it
        const uploadedDoc = docs.find(d => d.filename === newUrl || d.filename.includes(newUrl));

        if (uploadedDoc && uploadedDoc.id) {
          const realId = uploadedDoc.id.toString();
          setKbItems(prev => prev.map(item =>
            item.id === newItem.id ? { ...item, id: realId, status: 'indexed' } : item
          ));
        } else {
          setKbItems(prev => prev.map(item =>
            item.id === newItem.id ? { ...item, status: 'indexed' } : item
          ));
        }

      } else {
        // Fallback if no summary returned (shouldn't happen)
        const successMsg: Message = {
          role: 'assistant',
          content: `✅ Successfully added and indexed ${providerName} page: ${newUrl}\n\nYou can now ask questions about it.`
        };
        setMessages(prev => [...prev, successMsg]);

        // Create a conversation if we don't have one
        let convId = currentConversationId;
        if (!convId) {
          try {
            const newConv = await createConversation(user?.username);
            convId = newConv.conversationId;
            setCurrentConversationId(convId);
            localStorage.setItem('currentConversationId', convId.toString());
          } catch (e) {
            console.error('Failed to create conversation for URL indexing:', e);
            convId = 0; // Fallback
          }
        }

        // Persist the fallback message to the database
        if (convId) {
          try {
            await saveConversationMessage(convId, successMsg.role, successMsg.content);
            console.log('Saved fallback message to conversation:', convId);
          } catch (e) {
            console.warn('Failed to persist fallback message:', e);
          }
        }

        const existingSession = chatSessions.find(s => s.conversationId === convId);
        if (!existingSession && convId) {
          const newSession: ChatSession = {
            conversationId: convId,
            title: `Indexed: ${newUrl.substring(0, 40)}${newUrl.length > 40 ? '...' : ''}`,
            timestamp: new Date(),
            messages: [...messages, successMsg]
          };
          setChatSessions(prev => [newSession, ...prev.filter(s => s.conversationId !== convId)]);
        } else if (existingSession) {
          setChatSessions(prev => prev.map(session =>
            session.conversationId === convId
              ? { ...session, messages: [...session.messages, successMsg], timestamp: new Date() }
              : session
          ));
        }
      }

    } catch (err: any) {
      console.error('Failed to load URL - Full error:', err);
      console.error('Error response:', err.response);
      console.error('Error message:', err.message);
      console.error('Error code:', err.code);

      // Remove item from list on error
      setKbItems(prev => prev.filter(item => item.id !== newItem.id));

      // Show detailed error message
      let errorMsg = 'Failed to add URL';

      if (err.response?.status === 401) {
        // Authentication error - need to login or check PAT
        const backendError = err.response?.data?.message || 'Authentication required. Please log in and ensure your Confluence PAT is saved in Settings.';
        errorMsg = backendError;
      } else if (err.response?.status === 404) {
        errorMsg = 'Page not found. Check if the URL is correct and you have access to this page.';
      } else if (err.response?.status === 400) {
        // Show the specific error message from backend
        const backendError = err.response?.data?.message || err.response?.data || 'Bad request';
        errorMsg = `${backendError}`;
      } else if (err.response?.status === 500) {
        const backendError = err.response?.data?.message || err.response?.data || 'Internal server error';
        errorMsg = `Server error: ${backendError}`;
      } else if (err.response?.data) {
        errorMsg = `Error: ${err.response.data.message || err.response.data}`;
      } else if (err.code === 'ERR_NETWORK' || err.message?.includes('Network Error')) {
        errorMsg = 'Cannot connect to backend server. Please check if the backend is running on port 8080.';
      } else if (err.message) {
        errorMsg = `Error: ${err.message}`;
      }

      setError(errorMsg);

      // Keep form open so user can try again or fix the URL
    } finally {
      setAddingUrl(false);
    }
  };

  const handleFileUpload = async (e: React.ChangeEvent<HTMLInputElement>, shouldAnalyze: boolean = true) => {
    const file = e.target.files?.[0];
    if (!file) return;

    // Use helper to determine file type
    const fileType = getFileType(file.name);
    const isMediaFile = isAudioVideoFile(file.name);

    const newItem: KnowledgeBaseItem = {
      id: Date.now().toString(), // Temporary ID, will be replaced on refresh
      name: file.name,
      type: fileType,
      status: isMediaFile && shouldAnalyze ? 'transcribing' : 'indexing',
      hasFile: fileType === 'pdf' || fileType === 'image' || isMediaFile
    };

    setKbItems(prev => [...prev, newItem]);
    e.target.value = '';
    setLoading(true);
    setError('');

    try {
      console.log(`Uploading file from Knowledge Base: ${file.name} (analyze: ${shouldAnalyze})`);

      const username = user?.username || 'admin';

      // If analyze is ON, we need a conversation for showing results
      let convId = currentConversationId;
      if (shouldAnalyze && !convId) {
        const newConv = await createConversation(username);
        convId = newConv.conversationId;
        setCurrentConversationId(convId);
        localStorage.setItem('currentConversationId', convId.toString());
      }

      // Construct context from user profile (only needed when analyzing)
      let contextPrompt = '';
      if (shouldAnalyze && user) {
        if (user.role) {
          contextPrompt += `My role is ${user.role}. `;
        }
        if (user.customPersona) {
          contextPrompt += `Please answer as per this persona: ${user.customPersona}. `;
        }
      }

      if (shouldAnalyze) {
        // Add user message for the upload
        const userMsg: Message = { role: 'user', content: `📎 Uploaded: ${file.name}` };
        setMessages(prev => [...prev, userMsg]);

        let summaryContent = '';

        if (isMediaFile) {
          // Audio/Video: Transcribe first, then analyze
          console.log('Transcribing audio/video file:', file.name);
          const transcription = await transcribeAudio(file);
          let transcriptionText = transcription.text || '';

          // Filter out any progress bar artifacts that may have leaked into the transcription
          if (transcriptionText) {
            transcriptionText = transcriptionText
              .split('\n')
              .filter(line => {
                // Filter out progress bar and download lines
                if (line.includes('MiB/s') || line.includes('iB/s')) return false;
                if (line.match(/\d+%\|/)) return false;
                if (line.includes('Downloading')) return false;
                if (line.includes('FileNotFoundError')) return false;
                if (line.includes('Skipping')) return false;
                return true;
              })
              .join('\n')
              .trim();
          }

          if (transcriptionText && transcriptionText.length > 50) {
            // Create a text file from transcription and upload it to vector DB
            const blob = new Blob([transcriptionText], { type: 'text/plain' });
            const transcriptFile = new File([blob], `${file.name}.transcript.txt`, { type: 'text/plain' });
            await confluenceApi.uploadDocument(transcriptFile);

            // Update status to indexing after transcription
            setKbItems(prev => prev.map(item =>
              item.id === newItem.id ? { ...item, status: 'indexing' } : item
            ));

            // Now analyze the transcription using AI to get intelligent summary
            try {
              const analysisPrompt = `Summarize this audio transcription in plain English. Write 2-4 sentences describing what is being discussed and any important points mentioned. Keep it simple and natural - no bullet points, no labels, no structured format.

Transcription:
${transcriptionText}`;

              const transcriptFileForAnalysis = new File(
                [new Blob([transcriptionText], { type: 'text/plain' })],
                `${file.name}.transcript.txt`,
                { type: 'text/plain' }
              );
              
              // Don't pass role context for transcription summaries - just summarize the content
              const analysis = await analyzeDocument(transcriptFileForAnalysis, analysisPrompt, undefined, user?.username);
              
              // Build clean summary
              summaryContent = `🎙️ **${file.name}**\n\n`;
              summaryContent += `${analysis.summary}\n\n`;
              summaryContent += `---\n**Transcript Preview:**\n> ${transcriptionText.substring(0, 300)}${transcriptionText.length > 300 ? '...' : ''}\n\n`;
              summaryContent += `*Full transcription (${transcriptionText.length} chars) saved to Knowledge Base.*`;
            } catch (analysisError) {
              console.warn('Failed to analyze transcription, showing raw preview:', analysisError);
              // Fallback to showing raw transcription if analysis fails
              const previewText = transcriptionText.substring(0, 500);
              summaryContent = `🎙️ **${file.name}** - Transcription Complete\n\n` +
                `**Preview:**\n${previewText}${transcriptionText.length > 500 ? '...' : ''}\n\n` +
                `*Full transcription (${transcriptionText.length} chars) has been added to your Knowledge Base.*`;
            }
          } else {
            summaryContent = `🎙️ **${file.name}**\n\n*No speech detected or transcription failed.*\n`;
          }
        } else {
          // Document/Image: Analyze and upload in parallel
          const [analysis] = await Promise.all([
            analyzeDocument(file, contextPrompt, undefined, user?.username),
            confluenceApi.uploadDocument(file)
          ]);

          console.log('Analysis result:', analysis);

          // Build summary message and show in chat
          summaryContent = `📄 **${file.name}**\n\n**Executive Summary:** ${analysis.summary}\n\n`;

          if (analysis.keyPoints && analysis.keyPoints.length > 0) {
            summaryContent += `**Key Points:**\n`;
            analysis.keyPoints.forEach(point => {
              summaryContent += `- ${point}\n`;
            });
          }

          if (analysis.errors && analysis.errors.length > 0) {
            summaryContent += `\n**Notes:**\n`;
            analysis.errors.forEach(err => {
              summaryContent += `- ${err}\n`;
            });
          }
        }

        const assistantMsg: Message = { role: 'assistant', content: summaryContent };
        setMessages(prev => [...prev, assistantMsg]);

        // Persist file upload summary to database if we have an active conversation
        if (convId) {
          try {
            await saveConversationMessage(convId, assistantMsg.role, assistantMsg.content);
            console.log('Saved file upload summary to conversation:', convId);
          } catch (e) {
            console.warn('Failed to persist file upload summary:', e);
          }
        }
      } else {
        // Silent upload - just add to vector DB without analysis
        console.log('Silent upload to vector DB:', file.name);
        await confluenceApi.uploadDocument(file);
      }

      // Refresh the document list to get the real ID from the backend
      const docs = await getDocuments();
      const uploadedDoc = docs.find(d => d.filename === file.name);

      if (uploadedDoc && uploadedDoc.id) {
        const realId = uploadedDoc.id.toString();
        setKbItems(prev => prev.map(item =>
          item.id === newItem.id ? { ...item, id: realId, status: 'indexed' } : item
        ));
      } else {
        // Fallback if we can't find it immediately (shouldn't happen often)
        setKbItems(prev => prev.map(item =>
          item.id === newItem.id ? { ...item, status: 'indexed' } : item
        ));
      }

    } catch (err: any) {
      console.error('Failed to upload file:', err);
      setKbItems(prev => prev.filter(item => item.id !== newItem.id));
      const errorMsg = err.response?.data?.message || err.response?.data?.error ||
        (typeof err.response?.data === 'string' ? err.response?.data : null) || err.message || 'Unknown error';
      setError('Failed to upload ' + (shouldAnalyze ? 'and analyze ' : '') + 'document: ' + errorMsg);
    } finally {
      setLoading(false);
    }
  };

  const getFileIcon = (type: string) => {
    switch (type) {
      case 'pdf':
        return '📄';
      case 'text':
        return '📝';
      case 'image':
        return '🖼️';
      case 'url':
        return '🔗';
      default:
        return '📄';
    }
  };

  // Chat history functions
  const handleNewChat = async () => {
    try {
      const username = user?.username || 'admin';

      // Create a new conversation via backend API
      const newConv = await createConversation(username);
      console.log('Created new conversation:', newConv);

      // Clear messages and set new conversationId
      setMessages([]);
      setCurrentConversationId(newConv.conversationId);
      localStorage.setItem('currentConversationId', newConv.conversationId.toString());

      // Refresh usage stats
      const usage = await getConversationUsageById(newConv.conversationId);
      setConversationUsage(usage);
    } catch (err) {
      console.error('Failed to start new conversation:', err);
      // Fallback - just clear local state
      setMessages([]);
      setCurrentConversationId(null);
      localStorage.removeItem('currentConversationId');
    }
  };

  const handleLoadChat = (conversationId: number) => {
    const session = chatSessions.find(s => s.conversationId === conversationId);

    if (session) {
      // Restore metadata from localStorage when switching conversations
      const messagesWithMetadata = restoreMessageMetadata(session.messages, conversationId);
      setMessages(messagesWithMetadata);
      setCurrentConversationId(session.conversationId);
      localStorage.setItem('currentConversationId', session.conversationId.toString());
    }
  };

  const handleDeleteChat = async (conversationId: number) => {
    try {
      const session = chatSessions.find(s => s.conversationId === conversationId);

      // Delete by database ID
      await deleteConversationById(conversationId);

      // Update local state
      setChatSessions(prev => prev.filter(s => s.conversationId !== conversationId));

      // If we deleted the current conversation, clear it
      if (currentConversationId === conversationId) {
        setMessages([]);
        setCurrentConversationId(null);
        localStorage.removeItem('currentConversationId');
      }
      console.log('Deleted conversation:', conversationId);
    } catch (err: any) {
      console.error('Failed to delete conversation:', err);
      // Remove from UI if it's a 404 (already deleted)
      if (err.response?.status === 404) {
        setChatSessions(prev => prev.filter(s => s.conversationId !== conversationId));
      }
    }
  };

  // Delete Knowledge Base item
  const handleDeleteKbItem = async (itemId: string) => {
    try {
      const itemToDelete = kbItems.find(item => item.id === itemId);

      if (itemToDelete?.type === 'url') {
        if (itemToDelete.name.includes('gitlab')) {
          // GitLab items are virtual/triggered via API, no specific delete endpoint yet
          // Just proceed to remove from state
        } else {
          await confluenceApi.deletePage(itemToDelete.name);
        }
      } else {
        // Fallback to document deletion for files
        // The deleteDocument API expects the document ID (numeric)
        await deleteDocument(itemId);
      }

      // Remove from local state
      setKbItems(prev => prev.filter(item => item.id !== itemId));
      console.log('Deleted document:', itemId);
    } catch (err: any) {
      console.error('Failed to delete document:', err);
      // Even if backend fails, remove from UI if it's 404
      if (err.response?.status === 404) {
        setKbItems(prev => prev.filter(item => item.id !== itemId));
      } else {
        setError('Failed to delete document: ' + (err.response?.data?.message || err.message));
      }
    }
  };

  return (
    <div style={{ display: 'flex', height: '100vh', overflow: 'hidden', fontFamily: 'system-ui, -apple-system, sans-serif' }}>
      <TourGuide
        run={runTour}
        setRun={setRunTour}
        onTourFinish={() => setShowTourButton(false)}
      />
      {/* Left Sidebar */}
      <div className="sidebar-container" style={{
        width: sidebarCollapsed ? '60px' : '220px',
        backgroundColor: '#fafbfc',
        borderRight: '1px solid #e8eaed',
        display: 'flex',
        flexDirection: 'column',
        padding: sidebarCollapsed ? '16px 8px' : '16px',
        justifyContent: 'space-between',
        transition: 'width 0.3s ease, padding 0.3s ease'
      }}>
        {/* Logo and Toggle */}
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: sidebarCollapsed ? 'center' : 'space-between', marginBottom: '16px' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '5px' }}>
            <img
              src="/logo/documind-logo.svg"
              alt="DocuMind Logo"
              style={{
                height: '44px',
                width: '44px',
                objectFit: 'contain',
                cursor: 'pointer'
              }}
              onClick={() => setSidebarCollapsed(!sidebarCollapsed)}
              title={sidebarCollapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            />
            {!sidebarCollapsed && (
              <div style={{ fontSize: '20px', fontWeight: 'bold', color: '#003D7A' }}>
                Docu<span style={{ color: '#0066CC' }}>Mind</span>
              </div>
            )}
          </div>
          {!sidebarCollapsed && (
            <button
              onClick={() => setSidebarCollapsed(true)}
              style={{
                background: 'none',
                border: 'none',
                cursor: 'pointer',
                padding: '4px',
                color: '#6c757d',
                fontSize: '14px'
              }}
              title="Collapse sidebar"
            >
              <i className="fas fa-chevron-left"></i>
            </button>
          )}
        </div>

        {/* Chat History Section */}
        <div className="chat-history-section" style={{ marginBottom: '16px' }}>
          <ChatHistory
            chatSessions={chatSessions}
            currentConversationId={currentConversationId}
            showChatHistory={showChatHistory}
            sidebarCollapsed={sidebarCollapsed}
            onToggleChatHistory={() => setShowChatHistory(!showChatHistory)}
            onNewChat={handleNewChat}
            onLoadChat={handleLoadChat}
            onDeleteChat={handleDeleteChat}
          />
        </div>

        {/* GitLab Requests Section */}
        <div className="gitlab-requests-section" style={{ marginBottom: '16px' }}>
          <GitLabRequests
            items={gitLabItems}
            showGitLabRequests={showGitLabRequests}
            sidebarCollapsed={sidebarCollapsed}
            showAddGitLab={showAddGitLab}
            newGitLabUrl={newGitLabUrl}
            addingGitLab={addingGitLab}
            onToggleGitLabRequests={() => setShowGitLabRequests(!showGitLabRequests)}
            onDeleteRequest={handleDeleteKbItem}
            onSelectRequest={(item) => {
              // Start a new chat or load context if needed
              console.log('Selected GitLab Item:', item);
            }}
            onExpandSidebar={() => setSidebarCollapsed(false)}
            onSetShowAddGitLab={setShowAddGitLab}
            onSetNewGitLabUrl={setNewGitLabUrl}
            onAddGitLabRequest={handleAddGitLabRequest}
          />
        </div>

        {/* Knowledge Base Section */}
        <div className="knowledge-base-section" style={{ flex: 1, display: 'flex', flexDirection: 'column', minHeight: 0 }}>
          <KnowledgeBase
            kbItems={knowledgeBaseItems}
            showKnowledgeBase={showKnowledgeBase}
            sidebarCollapsed={sidebarCollapsed}
            showAddUrl={showAddUrl}
            newUrl={newUrl}
            addingUrl={addingUrl}
            analyzeAfterUpload={analyzeAfterUpload}
            onToggleKnowledgeBase={() => setShowKnowledgeBase(!showKnowledgeBase)}
            onSetShowAddUrl={setShowAddUrl}
            onSetNewUrl={setNewUrl}
            onAddUrl={handleAddUrl}
            onDeleteKbItem={handleDeleteKbItem}
            onFileUpload={handleFileUpload}
            onExpandSidebar={() => setSidebarCollapsed(false)}
            onToggleAnalyzeAfterUpload={() => setAnalyzeAfterUpload(!analyzeAfterUpload)}
          />
        </div>

        {/* User Profile Section at Bottom */}
        <div className="user-profile-section" style={{
          borderTop: '1px solid #e8eaed',
          paddingTop: sidebarCollapsed ? '12px' : '16px',
          display: 'flex',
          alignItems: 'center',
          justifyContent: sidebarCollapsed ? 'center' : 'space-between',
          flexDirection: sidebarCollapsed ? 'column' : 'row',
          gap: sidebarCollapsed ? '8px' : '0'
        }}>
          <div style={{
            display: 'flex',
            alignItems: 'center',
            gap: sidebarCollapsed ? '0' : '10px',
            flexDirection: sidebarCollapsed ? 'column' : 'row'
          }}>
            <div style={{
              width: '40px',
              height: '40px',
              borderRadius: '50%',
              background: 'linear-gradient(135deg, #0066CC 0%, #00A3E0 100%)',
              color: 'white',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              fontSize: '14px',
              fontWeight: '600',
              boxShadow: '0 2px 4px rgba(0, 102, 204, 0.2)'
            }}>
              {user?.displayName?.split(' ').map(n => n[0]).join('').substring(0, 2).toUpperCase() || 'G'}
            </div>
            {!sidebarCollapsed && (
              <div style={{ display: 'flex', flexDirection: 'column' }}>
                <span style={{ fontSize: '14px', fontWeight: '600', color: '#003D7A' }}>
                  {user?.displayName || 'Guest'}
                </span>
                <span style={{ fontSize: '12px', color: '#0066CC' }}>
                  {user?.role || 'Backend Engineer'}
                </span>
              </div>
            )}
          </div>
          <button
            onClick={() => {
              console.log('Settings clicked, opening ProfileModal');
              setShowProfileModal(true);
            }}
            style={{
              color: '#0066CC',
              fontSize: '18px',
              background: 'none',
              border: 'none',
              cursor: 'pointer',
              padding: '8px',
              borderRadius: '8px',
              transition: 'background-color 0.2s'
            }}
            onMouseEnter={(e) => e.currentTarget.style.backgroundColor = '#f0f7ff'}
            onMouseLeave={(e) => e.currentTarget.style.backgroundColor = 'transparent'}
            title="Profile settings"
          >
            <i className="fas fa-cog"></i>
          </button>
        </div>

        {/* Footer */}
        <div style={{
          marginTop: '16px',
          paddingTop: '12px',
          borderTop: '1px solid #e8eaed',
          textAlign: 'center',
          color: '#6b7280',
          fontSize: sidebarCollapsed ? '9px' : '10px',
          lineHeight: '1.3'
        }}>
          {sidebarCollapsed ? (
            <>
              <span>© 2026</span><br />
              <span>OpenText</span>
            </>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
              {/* <p style={{ margin: 0 }}>
                Copyright © 2026 Open Text. All Rights Reserved.
                </p> */}
              {showTourButton && (
                <button
                  onClick={() => setRunTour(true)}
                  style={{
                    background: 'none',
                    border: 'none',
                    color: '#0066CC',
                    textDecoration: 'underline',
                    cursor: 'pointer',
                    fontSize: '11px',
                    padding: 0
                  }}
                >
                  Take a Tour
                </button>
              )}
            </div>
          )}
        </div>
      </div>

      {/* Main Content Area */}
      <div
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
        onDrop={handleDrop}
        style={{ flex: 1, display: 'flex', flexDirection: 'column', backgroundColor: 'white', position: 'relative' }}
      >
        <DragDropOverlay isDragging={isDragging} />
        {/* Chat Messages Area */}
        <div className="chat-window-container" style={{ flex: 1, overflow: 'hidden', display: 'flex', flexDirection: 'column' }}>
          <ChatWindow
            messages={messages}
            loading={loading}
            onPostToGitLab={handlePostToGitLab}
            onRephrase={handleRephrase}
          />
        </div>

        {/* Bottom Input Area */}
        <div className="chat-input-container">
          <ChatInput
            inputQuestion={inputQuestion}
            setInputQuestion={setInputQuestion}
            handleAskQuestion={handleAskQuestion}
            loading={loading}
            error={error}
            onClearError={() => setError('')}
            handleAttachment={handleAttachment}
            handleVoiceInput={handleVoiceInput}
            selectedModel={selectedModel}
            onModelChange={setSelectedModel}
            availableModels={availableModels}
            modelsLoading={modelsLoading}
          />
        </div>
      </div>

      {showProfileModal && (
        <ProfileModal
          isOpen={showProfileModal}
          onClose={() => {
            console.log('ProfileModal closing');
            setShowProfileModal(false);
            loadCredentials();
          }}
          user={user}
        />
      )}
    </div>
  );
};

export default Home;
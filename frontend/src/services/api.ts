import axios, { AxiosResponse } from 'axios';
import {
  ConfluenceLoadRequest,
  ConfluenceLoadResponse,
  MergeRequestReviewResponse,
  CommitReviewResponse,
} from '../types';

const API_BASE_URL = process.env.REACT_APP_API_BASE_URL || 'http://localhost:8080';

const api = axios.create({
  baseURL: API_BASE_URL,
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 180000, // 3 minutes for Confluence page loading/analysis
});

// Add request interceptor for debugging
api.interceptors.request.use(
  (config) => {
    console.log('Making API request to:', (config.baseURL || '') + (config.url || ''));
    console.log('Request headers:', config.headers);
    if (config.data) {
      console.log('Request body:', config.data);
    }
    return config;
  },
  (error) => {
    return Promise.reject(error);
  }
);

// Add response interceptor for debugging
api.interceptors.response.use(
  (response) => {
    console.log('API response received:', response.status);
    return response;
  },
  (error) => {
    console.error('API request failed:', error.message);
    console.error('Request URL:', error.config?.url);
    console.error('Base URL:', error.config?.baseURL);
    return Promise.reject(error);
  }
);

export interface DocumentAnalysisResponse {
  summary: string;
  keyPoints: string[];
  errors: string[];
  metadata: Record<string, any>;
}

export type CredentialProvider =
  | 'CONFLUENCE'
  | 'VALUEEDGE'
  | 'GITHUB'
  | 'GITLAB'
  | 'BITBUCKET'
  | 'JIRA'
  | 'AZURE_DEVOPS'
  | 'GENERIC';

export interface ProviderInfo {
  id: CredentialProvider;
  displayName: string;
  description: string;
}

export interface CredentialResponse {
  id: string;
  userId: string;
  provider: CredentialProvider;
  label: string;
  maskedToken: string;
  baseUrl?: string;
  createdAt: string;
  updatedAt: string;
}

export interface CredentialRequest {
  provider: CredentialProvider;
  label: string;
  token: string;
  baseUrl?: string;
}

export const analyzeDocument = async (file: File, question?: string, password?: string, username?: string): Promise<DocumentAnalysisResponse> => {
  const form = new FormData();
  form.append('file', file);
  if (question && question.trim()) {
    form.append('question', question);
  }
  if (password && password.trim()) {
    form.append('password', password);
  }
  if (username && username.trim()) {
    form.append('username', username);
  }
  const response: AxiosResponse<DocumentAnalysisResponse> = await api.post('/analyze/document', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  });
  return response.data;
};

// Transcription response interface
export interface TranscriptionResponse {
  text: string;
  duration?: number;
  language?: string;
  segments?: { start: number; end: number; text: string }[];
  status: string;
  filename?: string;
}

// Transcribe audio/video file
export const transcribeAudio = async (file: File, language?: string): Promise<TranscriptionResponse> => {
  const form = new FormData();
  form.append('file', file);
  if (language) {
    form.append('language', language);
  }
  const response: AxiosResponse<TranscriptionResponse> = await api.post('/api/transcribe', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 600000, // 10 minutes for large audio files
  });
  return response.data;
};

export const confluenceApi = {
  // Ask with conversationId for stable context tracking
  ask: async (question: string, username?: string, conversationId?: number | null, modelId?: string): Promise<ChatResponse> => {
    const headers: Record<string, string> = { 'Content-Type': 'text/plain' };
    if (username) {
      headers['X-Username'] = username;
    }
    if (conversationId !== null && conversationId !== undefined) {
      headers['X-Conversation-Id'] = conversationId.toString();
    }
    if (modelId) {
      headers['X-Model-Id'] = modelId;
    }
    const response: AxiosResponse<ChatResponse> = await api.post('/api/ask', question, {
      headers,
    });
    return response.data;
  },

  // Admin - Load single page/document into knowledge base (token optional for public URLs)
  loadPage: async (
    pageUrl: string,
    accessToken?: string,
    username?: string
  ): Promise<ConfluenceLoadResponse> => {
    const body: any = { pageUrl };

    if (accessToken && accessToken.trim()) {
      body.accessToken = accessToken;
      console.log('Adding accessToken to request body');
    }

    // Send username in body instead of header to avoid CORS issues
    if (username && username.trim()) {
      body.username = username;
      console.log('Adding username to request body:', username);
    }

    console.log('loadPage request body:', { ...body, accessToken: body.accessToken ? '[HIDDEN]' : undefined });
    const response: AxiosResponse<ConfluenceLoadResponse> = await api.post(
      '/admin/confluence/load-page',
      body
    );
    return response.data;
  },

  // Get available models
  getAvailableModels: async (): Promise<string[]> => {
    const response: AxiosResponse<string[]> = await api.get('/api/models');
    return response.data;
  },

  // Admin - Upload document file to knowledge base
  uploadDocument: async (file: File): Promise<ConfluenceLoadResponse> => {
    const form = new FormData();
    form.append('file', file);
    const response: AxiosResponse<ConfluenceLoadResponse> = await api.post(
      '/admin/confluence/upload-document',
      form,
      { headers: { 'Content-Type': 'multipart/form-data' } }
    );
    return response.data;
  },

  // Admin - Upload document file to knowledge base with progress callback
  uploadDocumentWithProgress: async (
    file: File, 
    onProgress?: (progress: number) => void
  ): Promise<ConfluenceLoadResponse> => {
    const form = new FormData();
    form.append('file', file);
    const response: AxiosResponse<ConfluenceLoadResponse> = await api.post(
      '/admin/confluence/upload-document',
      form,
      { 
        headers: { 'Content-Type': 'multipart/form-data' },
        onUploadProgress: (progressEvent) => {
          if (progressEvent.total && onProgress) {
            const progress = Math.round((progressEvent.loaded * 100) / progressEvent.total);
            onProgress(progress);
          }
        }
      }
    );
    return response.data;
  },

  // Delete Confluence page content
  deletePage: async (url: string): Promise<any> => {
    return api.post('/admin/confluence/delete', { url });
  },


};

// GitLab API
export const gitlabApi = {
  // Load GitLab repository content (README, files, wiki)
  loadPage: async (
    url: string,
    accessToken?: string,
    username?: string,
    model?: string
  ): Promise<ConfluenceLoadResponse> => {
    const body: any = { url, model };

    if (accessToken && accessToken.trim()) {
      body.accessToken = accessToken;
      console.log('Adding GitLab accessToken to request');
    }

    if (username && username.trim()) {
      body.username = username;
      console.log('Adding username to GitLab request:', username);
    }

    console.log('GitLab loadPage request:', { ...body, accessToken: body.accessToken ? '[HIDDEN]' : undefined });
    const response: AxiosResponse<ConfluenceLoadResponse> = await api.post(
      '/admin/gitlab/load-page',
      body
    );
    return response.data;
  },

  // Delete GitLab page content
  deletePage: async (url: string): Promise<any> => {
    return api.post('/admin/gitlab/delete', { url });
  },

  // Review GitLab Merge Request
  reviewMergeRequest: async (
    url: string,
    accessToken?: string,
    username?: string,
    conversationId?: number | null,
    model?: string
  ): Promise<MergeRequestReviewResponse> => {
    const body: any = { url, model };

    if (accessToken && accessToken.trim()) {
      body.accessToken = accessToken;
      console.log('Adding GitLab accessToken to MR review request');
    }

    if (username && username.trim()) {
      body.username = username;
      console.log('Adding username to MR review request:', username);
    }

    if (conversationId !== null && conversationId !== undefined) {
      body.conversationId = conversationId;
      console.log('Adding conversationId to MR review request:', conversationId);
    }

    console.log('GitLab reviewMergeRequest request:', { ...body, accessToken: body.accessToken ? '[HIDDEN]' : undefined });
    const response: AxiosResponse<MergeRequestReviewResponse> = await api.post(
      '/admin/gitlab/review-mr',
      body
    );
    return response.data;
  },

  // Review GitLab Commit
  // Rephrase content for comment
  rephrase: async (content: string, username?: string): Promise<{ rephrased: string }> => {
    const response = await api.post('/admin/gitlab/rephrase-comment', { content, username });
    return response.data;
  },

  reviewCommit: async (
    url: string,
    accessToken?: string,
    username?: string,
    conversationId?: number | null,
    model?: string
  ): Promise<CommitReviewResponse> => {
    const body: any = { url, model };

    if (accessToken && accessToken.trim()) {
      body.accessToken = accessToken;
      console.log('Adding GitLab accessToken to Commit review request');
    }

    if (username && username.trim()) {
      body.username = username;
      console.log('Adding username to Commit review request:', username);
    }

    if (conversationId !== null && conversationId !== undefined) {
      body.conversationId = conversationId;
      console.log('Adding conversationId to Commit review request:', conversationId);
    }

    console.log('GitLab reviewCommit request:', { ...body, accessToken: body.accessToken ? '[HIDDEN]' : undefined });
    const response: AxiosResponse<CommitReviewResponse> = await api.post(
      '/admin/gitlab/review-commit',
      body
    );
    return response.data;
  },

  // Post comment to GitLab Merge Request
  postComment: async (
    url: string,
    accessToken: string,
    comment: string,
    username?: string
  ): Promise<{ status: string; message: string }> => {
    const response: AxiosResponse<{ status: string; message: string }> = await api.post(
      '/admin/gitlab/post-comment',
      { url, accessToken, comment, username }
    );
    return response.data;
  },

  // Health check
  health: async (): Promise<{ status: string; service: string; supportedContentTypes: string[] }> => {
    const response = await api.get('/admin/gitlab/health');
    return response.data;
  },
};

// Credential management API
export const credentialApi = {
  // Get all supported providers
  getProviders: async (): Promise<ProviderInfo[]> => {
    const response: AxiosResponse<ProviderInfo[]> = await api.get('/api/credentials/providers');
    return response.data;
  },

  // Get all credentials for current user
  getAll: async (): Promise<CredentialResponse[]> => {
    const response: AxiosResponse<CredentialResponse[]> = await api.get('/api/credentials');
    return response.data;
  },

  // Get credentials by provider
  getByProvider: async (provider: CredentialProvider): Promise<CredentialResponse[]> => {
    const response: AxiosResponse<CredentialResponse[]> = await api.get(`/api/credentials/provider/${provider}`);
    return response.data;
  },

  // Get a single credential
  getById: async (id: string): Promise<CredentialResponse> => {
    const response: AxiosResponse<CredentialResponse> = await api.get(`/api/credentials/${id}`);
    return response.data;
  },

  // Create a new credential
  create: async (request: CredentialRequest): Promise<CredentialResponse> => {
    const response: AxiosResponse<CredentialResponse> = await api.post('/api/credentials', request);
    return response.data;
  },

  // Update an existing credential
  update: async (id: string, request: CredentialRequest): Promise<CredentialResponse> => {
    const response: AxiosResponse<CredentialResponse> = await api.put(`/api/credentials/${id}`, request);
    return response.data;
  },

  // Delete a credential
  delete: async (id: string): Promise<void> => {
    await api.delete(`/api/credentials/${id}`);
  },
};

// User Profile & Authentication API
export interface LoginRequest {
  username: string;
  password: string;
}

export interface UserProfile {
  id: number;
  username: string;
  displayName: string;
  role: string;
  confluencePat: string;
  customPersona: string;
}

export interface LoginResponse {
  token: string;
  profile: UserProfile;
  message: string;
}

export const authApi = {
  // Login
  login: async (request: LoginRequest): Promise<LoginResponse> => {
    const response: AxiosResponse<LoginResponse> = await api.post('/api/auth/login', request);
    return response.data;
  },

  // Get user profile
  getProfile: async (username: string): Promise<UserProfile> => {
    const response: AxiosResponse<UserProfile> = await api.get(`/api/auth/profile/${username}`);
    return response.data;
  },

  // Update user profile
  updateProfile: async (username: string, profile: Partial<UserProfile>): Promise<UserProfile> => {
    console.log('api.ts: updateProfile called with:', { username, profile });
    const response: AxiosResponse<UserProfile> = await api.put(`/api/auth/profile/${username}`, profile);
    console.log('api.ts: updateProfile response:', response.data);
    return response.data;
  },

  // Update Confluence PAT
  updateConfluencePat: async (username: string, confluencePat: string): Promise<{ message: string }> => {
    const response: AxiosResponse<{ message: string }> = await api.put(
      `/api/auth/profile/${username}/pat`,
      { confluencePat }
    );
    return response.data;
  },

  // Get available roles
  getRoles: async (): Promise<string[]> => {
    const response: AxiosResponse<string[]> = await api.get('/api/auth/roles');
    return response.data;
  },

  // Get user persona
  getPersona: async (username: string): Promise<{ persona: string }> => {
    const response: AxiosResponse<{ persona: string }> = await api.get(`/api/auth/persona/${username}`);
    return response.data;
  },

  // Change password
  changePassword: async (username: string, oldPassword: string, newPassword: string): Promise<{ message: string }> => {
    const response: AxiosResponse<{ message: string }> = await api.post('/api/auth/change-password', {
      username,
      oldPassword,
      newPassword
    });
    return response.data;
  },
};

export interface DocumentEntry {
  id: number;
  filename: string;
  contentType: string;
  size: number;
  uploadDate: string;
}

export interface DocumentFileStatus {
  hasFile: boolean;
  mimeType: string;
  filename: string;
}

export interface MessageDTO {
  role: string;
  content: string;
  timestamp: string;
}

export interface ConversationDTO {
  id: number;
  lastActivity: string;
  messages: MessageDTO[];
}

export interface ChatResponse {
  answer: string;
  conversationId: number;
}

export type ModelListResponse = string[];

// Conversation usage/limits (similar to ChatGPT/Claude)
export interface ConversationUsage {
  messageCount: number;
  maxMessages: number;
  remainingMessages: number;
  estimatedTokens: number;
  maxTokens: number;
  remainingTokens: number;
  limitReached: boolean;
  usagePercentage: number;
}

export const getDocuments = async (): Promise<DocumentEntry[]> => {
  const response = await api.get<DocumentEntry[]>('/api/documents');
  return response.data;
};

// Delete a single document by ID (also removes embeddings)
export const deleteDocument = async (id: string | number): Promise<string> => {
  const response = await api.delete<string>(`/api/documents/${id}`);
  return response.data;
};

// Check if document has viewable file
export const checkDocumentFile = async (id: string | number): Promise<DocumentFileStatus> => {
  const response = await api.get<DocumentFileStatus>(`/api/documents/${id}/has-file`);
  return response.data;
};

// Get document view URL
export const getDocumentViewUrl = (id: string | number): string => {
  return `${API_BASE_URL}/api/documents/${id}/view`;
};

export const getConversations = async (username?: string): Promise<ConversationDTO[]> => {
  const headers: Record<string, string> = {};
  if (username) {
    headers['X-Username'] = username;
  }
  const response = await api.get<ConversationDTO[]>('/api/conversations', { headers });
  return response.data;
};

// Get conversation by database ID
export const getConversationById = async (id: number): Promise<ConversationDTO> => {
  const response = await api.get<ConversationDTO>(`/api/conversations/${id}`);
  return response.data;
};

// Delete a conversation by database ID
export const deleteConversationById = async (id: number): Promise<string> => {
  const response = await api.delete<string>(`/api/conversations/${id}`);
  return response.data;
};

// Create a new conversation
// Returns conversationId which should be used for all subsequent messages
export const createConversation = async (username?: string): Promise<{ conversationId: number; message: string }> => {
  const headers: Record<string, string> = {};
  if (username) {
    headers['X-Username'] = username;
  }
  const response = await api.post<{ conversationId: number; message: string }>('/api/conversations/new', {}, { headers });
  return response.data;
};

// Get conversation usage by conversationId
export const getConversationUsageById = async (conversationId: number): Promise<ConversationUsage> => {
  const response = await api.get<ConversationUsage>(`/api/conversations/${conversationId}/usage`);
  return response.data;
};

// Save a message to a conversation
export const saveConversationMessage = async (
  conversationId: number,
  role: 'user' | 'assistant',
  content: string,
  username?: string
): Promise<{ status: string }> => {
  const headers: Record<string, string> = {};
  if (username) {
    headers['X-Username'] = username;
  }
  const response = await api.post<{ status: string }>(
    `/api/conversations/${conversationId}/messages`,
    { role, content, username },
    { headers }
  );
  return response.data;
};

export default api;
// API Request/Response Types

export interface ConfluenceLoadRequest {
  pageUrl: string;
  accessToken: string;
}

export interface ConfluenceLoadResponse {
  status: 'success' | 'error';
  message: string;
  summary?: string;
}

// GitLab Merge Request Review Response
export interface MergeRequestReviewResponse {
  status: 'success' | 'error';
  message?: string;
  review?: string;
  mrTitle?: string;
  mrAuthor?: string;
  projectPath?: string;
  mrIid?: string;
  webUrl?: string;
  changesCount?: number;
  sourceBranch?: string;
  targetBranch?: string;
  conversationId?: number;
}

// GitLab Commit Review Response
export interface CommitReviewResponse {
  status: 'success' | 'error';
  message?: string;
  review?: string;
  commitSha?: string;
  commitShortId?: string;
  commitAuthor?: string;
  commitMessage?: string;
  projectPath?: string;
  webUrl?: string;
  changesCount?: number;
  conversationId?: number;
}

export interface LoadResult {
  url: string;
  status: 'success' | 'error';
  message: string;
}

export interface ConfluenceLoadingState {
  loading: boolean;
  message?: string;
  successCount?: number;
  failCount?: number;
  results?: LoadResult[];
}

export interface SearchResultsState {
  error?: string;
  results?: string[];
}

export interface SampleSegmentsState {
  error?: string;
  segments?: string[];
}

// Component Props Types

export interface NavigationProps {
  currentPage: 'home' | 'settings';
}

export interface LoadingSpinnerProps {
  message?: string;
}

export interface AlertProps {
  type: 'primary' | 'secondary' | 'success' | 'danger' | 'warning' | 'info' | 'light' | 'dark';
  children: React.ReactNode;
  onClose?: () => void;
}

export interface CardProps {
  title: string;
  icon?: string;
  bgColor?: 'primary' | 'secondary' | 'success' | 'danger' | 'warning' | 'info' | 'light' | 'dark';
  children: React.ReactNode;
}

export interface Message {
  role: 'user' | 'assistant';
  content: string;
  metadata?: {
    type?: 'gitlab-review' | 'gitlab-rephrased' | 'confluence';
    url?: string;
    mrNumber?: string;
  };
}

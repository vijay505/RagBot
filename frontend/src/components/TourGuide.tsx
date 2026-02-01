import React from 'react';
import ReactJoyride, { CallBackProps, STATUS, Step } from 'react-joyride';
import { useAuth } from '../contexts/AuthContext';

interface TourGuideProps {
  run: boolean;
  setRun: (run: boolean) => void;
  onTourFinish?: () => void;
}

const TourGuide: React.FC<TourGuideProps> = ({ run, setRun, onTourFinish }) => {
  const { user } = useAuth();

  const handleCallback = (data: CallBackProps) => {
    const { status } = data;
    const finishedStatuses: string[] = [STATUS.FINISHED, STATUS.SKIPPED];

    if (finishedStatuses.includes(status)) {
      setRun(false);
      // Optional: Save to local storage that tour is completed
      localStorage.setItem('tour_completed', 'true');
      if (onTourFinish) {
        onTourFinish();
      }
    }
  };

  const steps: Step[] = [
    {
      target: 'body',
      placement: 'center',
      title: `Welcome, ${user?.displayName || 'User'}!`,
      content: 'Welcome to DocuMind! Your AI-powered assistant for code reviews, documentation, and knowledge management. Let us show you around!',
      disableBeacon: true,
    },
    {
      target: '.sidebar-container',
      content: 'This sidebar is your command center for managing chats, code reviews, and your knowledge base.',
      placement: 'right',
    },
    {
      target: '.chat-history-section',
      content: 'Access your previous conversations here. Each chat maintains context, so you can ask follow-up questions anytime!',
      placement: 'right',
    },
    {
      target: '.gitlab-requests-section',
      content: 'GitLab Reviews: Paste a GitLab Merge Request or Commit URL to get an AI-powered code review. Ask follow-up questions like "give me test cases" or "what are the suggestions?"',
      placement: 'right',
    },
    {
      target: '.knowledge-base-section',
      content: 'Knowledge Base: Add Confluence pages, GitLab repos, or upload files (PDF, DOCX, TXT). The AI will use this context to answer your questions.',
      placement: 'right',
    },
    {
      target: '.chat-window-container',
      content: 'Your conversation appears here. After a code review or document upload, ask follow-up questions - the AI remembers the context!',
      placement: 'center',
    },
    {
      target: '.chat-input-container',
      content: 'Type your questions here. You can also use voice input, attach files directly, or paste URLs to analyze.',
      placement: 'top',
    },
    {
      target: '.user-profile-section',
      content: 'Configure your Personal Access Tokens (PATs) for GitLab/Confluence, set custom personas, and manage your AI preferences here.',
      placement: 'right',
    }
  ];

  return (
    <ReactJoyride
      steps={steps}
      run={run}
      continuous
      showSkipButton
      showProgress
      styles={{
        options: {
          zIndex: 10000,
          primaryColor: '#0066CC',
          backgroundColor: '#ffffff',
          textColor: '#333333',
        },
      }}
      callback={handleCallback}
    />
  );
};

export default TourGuide;

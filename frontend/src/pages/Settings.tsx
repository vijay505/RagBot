import React, { useState, useEffect, FormEvent } from 'react';
import Navigation from '../components/Navigation';
import { Alert } from '../components/Common';
import {
  credentialApi,
  CredentialResponse,
  CredentialRequest,
  CredentialProvider,
} from '../services/api';

// Import SVG icons
import confluenceIcon from '../assests/icons/confluence-1.svg';
import jiraIcon from '../assests/icons/jira-1.svg';
import gitlabIcon from '../assests/icons/gitlab-1.svg';
import valueedgeIcon from '../assests/icons/valueedge-1.svg';

// Provider configuration with SVG icons
interface ProviderConfig {
  id: CredentialProvider;
  name: string;
  description: string;
  icon: string;
  color: string;
  bgColor: string;
}

const PROVIDERS: ProviderConfig[] = [
  { id: 'CONFLUENCE', name: 'Confluence', description: 'Atlassian wiki & documentation', icon: confluenceIcon, color: '#0052CC', bgColor: '#E9F2FF' },
  { id: 'JIRA', name: 'Jira', description: 'Issue & project tracking', icon: jiraIcon, color: '#0052CC', bgColor: '#E9F2FF' },
  { id: 'GITLAB', name: 'GitLab', description: 'DevOps & source control', icon: gitlabIcon, color: '#FC6D26', bgColor: '#FFF4EE' },
  { id: 'VALUEEDGE', name: 'ValueEdge', description: 'OpenText ALM & work items', icon: valueedgeIcon, color: '#0073E6', bgColor: '#E6F2FF' },
];

const Settings: React.FC = () => {
  const [credentials, setCredentials] = useState<CredentialResponse[]>([]);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string>('');
  const [success, setSuccess] = useState<string>('');

  // Modal state
  const [selectedProvider, setSelectedProvider] = useState<ProviderConfig | null>(null);
  const [showModal, setShowModal] = useState<boolean>(false);
  const [editingCredential, setEditingCredential] = useState<CredentialResponse | null>(null);
  
  // Form state
  const [formLabel, setFormLabel] = useState<string>('');
  const [formToken, setFormToken] = useState<string>('');
  const [formBaseUrl, setFormBaseUrl] = useState<string>('');
  const [formLoading, setFormLoading] = useState<boolean>(false);

  useEffect(() => {
    loadCredentials();
  }, []);

  const loadCredentials = async () => {
    setLoading(true);
    try {
      const creds = await credentialApi.getAll();
      setCredentials(creds);
    } catch (err: any) {
      console.error('Failed to load credentials:', err);
      setError('Failed to load credentials');
    } finally {
      setLoading(false);
    }
  };

  const getCredentialForProvider = (providerId: CredentialProvider): CredentialResponse | undefined => {
    return credentials.find(c => c.provider === providerId);
  };

  const isProviderConnected = (providerId: CredentialProvider): boolean => {
    return credentials.some(c => c.provider === providerId);
  };

  const openConnectModal = (provider: ProviderConfig, existingCred?: CredentialResponse) => {
    setSelectedProvider(provider);
    if (existingCred) {
      setEditingCredential(existingCred);
      setFormLabel(existingCred.label);
      setFormToken('');
      setFormBaseUrl(existingCred.baseUrl || '');
    } else {
      setEditingCredential(null);
      setFormLabel(provider.name);
      setFormToken('');
      setFormBaseUrl('');
    }
    setShowModal(true);
    setError('');
  };

  const closeModal = () => {
    setShowModal(false);
    setSelectedProvider(null);
    setEditingCredential(null);
    setFormLabel('');
    setFormToken('');
    setFormBaseUrl('');
    setError('');
  };

  const handleDisconnect = async () => {
    if (!editingCredential) return;
    
    if (!window.confirm(`Disconnect ${selectedProvider?.name}? This will remove your saved token.`)) {
      return;
    }
    
    try {
      await credentialApi.delete(editingCredential.id);
      setCredentials(credentials.filter((c) => c.id !== editingCredential.id));
      setSuccess(`${selectedProvider?.name} disconnected`);
      closeModal();
      setTimeout(() => setSuccess(''), 3000);
    } catch (err: any) {
      setError('Failed to disconnect: ' + (err.message || 'Unknown error'));
    }
  };

  const handleSubmit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!selectedProvider) return;
    
    if (!formLabel.trim()) {
      setError('Please enter a label');
      return;
    }
    if (!editingCredential && !formToken.trim()) {
      setError('Please enter your access token');
      return;
    }

    setFormLoading(true);
    setError('');

    const request: CredentialRequest = {
      provider: selectedProvider.id,
      label: formLabel.trim(),
      token: formToken.trim(),
      baseUrl: formBaseUrl.trim() || undefined,
    };

    try {
      if (editingCredential) {
        const updated = await credentialApi.update(editingCredential.id, request);
        setCredentials(credentials.map((c) => (c.id === editingCredential.id ? updated : c)));
        setSuccess(`${selectedProvider.name} updated successfully`);
      } else {
        const created = await credentialApi.create(request);
        setCredentials([...credentials, created]);
        setSuccess(`${selectedProvider.name} connected successfully`);
      }
      closeModal();
      setTimeout(() => setSuccess(''), 3000);
    } catch (err: any) {
      setError('Failed to save: ' + (err.message || 'Unknown error'));
    } finally {
      setFormLoading(false);
    }
  };

  // Inline styles for the ChatGPT-like design
  const styles = {
    container: {
      maxWidth: '900px',
      margin: '0 auto',
      padding: '40px 20px',
    },
    header: {
      marginBottom: '8px',
      fontSize: '24px',
      fontWeight: 600,
      color: '#1a1a1a',
    },
    subheader: {
      color: '#666',
      marginBottom: '32px',
      fontSize: '14px',
    },
    grid: {
      display: 'grid',
      gridTemplateColumns: 'repeat(auto-fill, minmax(200px, 1fr))',
      gap: '16px',
    },
    card: {
      border: '1px solid #e5e5e5',
      borderRadius: '12px',
      padding: '20px',
      cursor: 'pointer',
      transition: 'all 0.2s ease',
      backgroundColor: '#fff',
      position: 'relative' as const,
    },
    cardHover: {
      boxShadow: '0 4px 12px rgba(0,0,0,0.1)',
      transform: 'translateY(-2px)',
    },
    cardConnected: {
      borderColor: '#10a37f',
      backgroundColor: '#f7fdf9',
    },
    iconContainer: {
      width: '48px',
      height: '48px',
      borderRadius: '10px',
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'center',
      fontSize: '24px',
      marginBottom: '12px',
    },
    cardTitle: {
      fontSize: '16px',
      fontWeight: 600,
      color: '#1a1a1a',
      marginBottom: '4px',
    },
    cardDescription: {
      fontSize: '13px',
      color: '#666',
      lineHeight: 1.4,
    },
    connectedBadge: {
      position: 'absolute' as const,
      top: '12px',
      right: '12px',
      backgroundColor: '#10a37f',
      color: '#fff',
      fontSize: '10px',
      fontWeight: 600,
      padding: '3px 8px',
      borderRadius: '12px',
    },
    modal: {
      position: 'fixed' as const,
      top: 0,
      left: 0,
      right: 0,
      bottom: 0,
      backgroundColor: 'rgba(0,0,0,0.5)',
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'center',
      zIndex: 1000,
    },
    modalContent: {
      backgroundColor: '#fff',
      borderRadius: '16px',
      padding: '32px',
      maxWidth: '480px',
      width: '90%',
      maxHeight: '90vh',
      overflow: 'auto',
    },
    modalHeader: {
      display: 'flex',
      alignItems: 'center',
      gap: '16px',
      marginBottom: '24px',
    },
    closeButton: {
      position: 'absolute' as const,
      top: '16px',
      right: '16px',
      background: 'none',
      border: 'none',
      fontSize: '24px',
      cursor: 'pointer',
      color: '#666',
    },
  };

  return (
    <>
      <Navigation currentPage="settings" />
      <div style={styles.container}>
        {/* Header */}
        <h1 style={styles.header}>Apps & Connectors</h1>
        <p style={styles.subheader}>
          Connect your apps to access documents and data sources directly from the Knowledge Assistant.
        </p>

        {/* Success/Error Messages */}
        {success && (
          <div style={{ marginBottom: '20px' }}>
            <Alert type="success">{success}</Alert>
          </div>
        )}
        {error && !showModal && (
          <div style={{ marginBottom: '20px' }}>
            <Alert type="danger">{error}</Alert>
          </div>
        )}

        {/* Loading State */}
        {loading ? (
          <div style={{ textAlign: 'center', padding: '40px' }}>
            <span className="spinner-border spinner-border-sm me-2"></span>
            Loading...
          </div>
        ) : (
          /* Provider Cards Grid */
          <div style={styles.grid}>
            {PROVIDERS.map((provider) => {
              const connected = isProviderConnected(provider.id);
              const existingCred = getCredentialForProvider(provider.id);
              
              return (
                <div
                  key={provider.id}
                  style={{
                    ...styles.card,
                    ...(connected ? styles.cardConnected : {}),
                  }}
                  onClick={() => openConnectModal(provider, existingCred)}
                  onMouseEnter={(e) => {
                    e.currentTarget.style.boxShadow = '0 4px 12px rgba(0,0,0,0.1)';
                    e.currentTarget.style.transform = 'translateY(-2px)';
                  }}
                  onMouseLeave={(e) => {
                    e.currentTarget.style.boxShadow = 'none';
                    e.currentTarget.style.transform = 'none';
                  }}
                >
                  {connected && <span style={styles.connectedBadge}>Connected</span>}
                  <div style={{ ...styles.iconContainer, backgroundColor: provider.bgColor }}>
                    <img src={provider.icon} alt={provider.name} style={{ width: '32px', height: '32px' }} />
                  </div>
                  <div style={styles.cardTitle}>{provider.name}</div>
                  <div style={styles.cardDescription}>{provider.description}</div>
                  {connected && existingCred && (
                    <div style={{ marginTop: '8px', fontSize: '11px', color: '#10a37f' }}>
                      {existingCred.maskedToken}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        )}

        {/* Connection Modal */}
        {showModal && selectedProvider && (
          <div style={styles.modal} onClick={closeModal}>
            <div style={{ ...styles.modalContent, position: 'relative' }} onClick={(e) => e.stopPropagation()}>
              <button style={styles.closeButton} onClick={closeModal}>×</button>
              
              {/* Modal Header */}
              <div style={styles.modalHeader}>
                <div style={{ ...styles.iconContainer, backgroundColor: selectedProvider.bgColor }}>
                  <img src={selectedProvider.icon} alt={selectedProvider.name} style={{ width: '40px', height: '40px' }} />
                </div>
                <div>
                  <h2 style={{ margin: 0, fontSize: '20px', fontWeight: 600 }}>
                    {editingCredential ? 'Manage' : 'Connect'} {selectedProvider.name}
                  </h2>
                  <p style={{ margin: 0, fontSize: '14px', color: '#666' }}>
                    {selectedProvider.description}
                  </p>
                </div>
              </div>

              {error && (
                <div style={{ marginBottom: '16px' }}>
                  <Alert type="danger">{error}</Alert>
                </div>
              )}

              {/* Connection Form */}
              <form onSubmit={handleSubmit}>
                <div style={{ marginBottom: '16px' }}>
                  <label style={{ display: 'block', marginBottom: '6px', fontWeight: 500, fontSize: '14px' }}>
                    Label
                  </label>
                  <input
                    type="text"
                    className="form-control"
                    placeholder={`My ${selectedProvider.name}`}
                    value={formLabel}
                    onChange={(e) => setFormLabel(e.target.value)}
                    style={{ borderRadius: '8px' }}
                  />
                </div>

                 <div style={{ marginBottom: '16px' }}>
                  <label style={{ display: 'block', marginBottom: '6px', fontWeight: 500, fontSize: '14px' }}>
                    {selectedProvider.id === 'VALUEEDGE' ? 'API Credentials' : 'Access Token'} {editingCredential && <span style={{ fontWeight: 400, color: '#666' }}>(leave blank to keep existing)</span>}
                  </label>
                  <input
                    type="password"
                    className="form-control"
                    placeholder={selectedProvider.id === 'VALUEEDGE' ? 'client_id:client_secret' : 'Paste your personal access token'}
                    value={formToken}
                    onChange={(e) => setFormToken(e.target.value)}
                    style={{ borderRadius: '8px' }}
                  />
                  <small style={{ color: '#666', fontSize: '12px' }}>
                    {selectedProvider.id === 'VALUEEDGE' 
                      ? 'Format: client_id:client_secret (colon-separated). Your credentials are encrypted and stored securely.'
                      : 'Your token is encrypted and stored securely'
                    }
                  </small>
                </div>

                <div style={{ marginBottom: '24px' }}>
                  <label style={{ display: 'block', marginBottom: '6px', fontWeight: 500, fontSize: '14px' }}>
                    Base URL <span style={{ fontWeight: 400, color: '#666' }}>(optional)</span>
                  </label>
                  <input
                    type="text"
                    className="form-control"
                    placeholder={`https://${selectedProvider.name.toLowerCase()}.yourcompany.com`}
                    value={formBaseUrl}
                    onChange={(e) => setFormBaseUrl(e.target.value)}
                    style={{ borderRadius: '8px' }}
                  />
                  <small style={{ color: '#666', fontSize: '12px' }}>
                    For self-hosted or enterprise instances
                  </small>
                </div>

                {/* Buttons */}
                <div style={{ display: 'flex', gap: '12px', justifyContent: 'flex-end' }}>
                  {editingCredential && (
                    <button
                      type="button"
                      className="btn btn-outline-danger"
                      onClick={handleDisconnect}
                      style={{ borderRadius: '8px' }}
                    >
                      Disconnect
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn btn-outline-secondary"
                    onClick={closeModal}
                    style={{ borderRadius: '8px' }}
                  >
                    Cancel
                  </button>
                  <button
                    type="submit"
                    className="btn btn-primary"
                    disabled={formLoading}
                    style={{ borderRadius: '8px', backgroundColor: '#10a37f', borderColor: '#10a37f' }}
                  >
                    {formLoading ? (
                      <>
                        <span className="spinner-border spinner-border-sm me-1"></span>
                        Saving...
                      </>
                    ) : editingCredential ? (
                      'Update'
                    ) : (
                      'Connect'
                    )}
                  </button>
                </div>
              </form>
            </div>
          </div>
        )}
      </div>
    </>
  );
};

export default Settings;
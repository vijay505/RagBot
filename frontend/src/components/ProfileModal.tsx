import React, { useState, useEffect } from 'react';
import { useAuth } from '../contexts/AuthContext';
import { authApi, credentialApi, UserProfile } from '../services/api';

interface ProfileModalProps {
  isOpen: boolean;
  onClose: () => void;
  user: UserProfile | null;
}
const ProfileModal: React.FC<ProfileModalProps> = ({ isOpen, onClose, user }) => {
  const { updateProfile, setGuestUser, user: authUser } = useAuth();
  // ALWAYS use authUser from context, not the prop, so updates are reflected immediately
  const currentUser = authUser || user;

  const [displayName, setDisplayName] = useState('');
  const [role, setRole] = useState('');
  const [confluencePat, setConfluencePat] = useState('');
  const [gitlabPat, setGitlabPat] = useState('');
  const [valueedgePat, setValueedgePat] = useState('');
  const [customPersona, setCustomPersona] = useState('');
  const [availableRoles, setAvailableRoles] = useState<string[]>([]);
  const [isLoading, setIsLoading] = useState(false);
  const [isSaving, setIsSaving] = useState(false);
  const [success, setSuccess] = useState('');
  const [error, setError] = useState('');

  // Debug: Log when user prop changes
  React.useEffect(() => {
    if (currentUser && isOpen) {
      console.log('ProfileModal: Current user from context:', { username: currentUser.username, role: currentUser.role });
    } else if (isOpen) {
      console.log('ProfileModal: No user found (Guest mode)');
    }
  }, [currentUser, isOpen]);

  // Load available roles and user data when modal opens
  useEffect(() => {
    if (isOpen) {
      if (currentUser) {
        setDisplayName(currentUser.displayName || 'Guest');
        setRole(currentUser.role || 'Backend Engineer');
        setCustomPersona(currentUser.customPersona || '');
      } else {
        // Guest mode - try to load default admin profile
        authApi.getProfile('admin').then(profile => {
          console.log('Loaded default admin profile for Guest');
          setDisplayName(profile.displayName);
          setRole(profile.role);
          setCustomPersona(profile.customPersona);
        }).catch(e => {
          console.warn('Could not load admin profile, using defaults', e);
          setDisplayName('Guest');
          setRole('Backend Engineer');
        });
      }

      // Initialize PATs from localStorage
      setConfluencePat(localStorage.getItem('confluence_pat') || '');
      setGitlabPat(localStorage.getItem('gitlab_pat') || '');
      setValueedgePat(localStorage.getItem('valueedge_pat') || '');

      // Load available roles
      authApi.getRoles().then(setAvailableRoles).catch(console.error);
    }
  }, [isOpen, currentUser]);

  if (!isOpen) return null;

  const handleSave = async () => {
    console.log('handleSave: Starting, user:', currentUser, 'isSaving:', isSaving);
    setIsSaving(true);
    setError('');
    setSuccess('');

    try {
      const username = currentUser?.username || 'admin';

      // 1. Update Core Profile (Role, Persona, DisplayName)
      try {
        if (currentUser) {
          await updateProfile({
            displayName,
            role,
            customPersona
          });
        } else {
          const updatedProfile = await authApi.updateProfile(username, {
            displayName,
            role,
            customPersona
          });
          setGuestUser(updatedProfile);
        }
      } catch (err) {
        console.error('Core profile update failed:', err);
        setError('Failed to update profile settings.');
        setIsSaving(false);
        return;
      }

      // 2. Update Confluence PAT if changed
      if (confluencePat.trim()) {
        try {
          await authApi.updateConfluencePat(username, confluencePat);
          localStorage.setItem('confluence_pat', confluencePat);
          localStorage.setItem('confluence_username', username);

          const existingCreds = await credentialApi.getByProvider('CONFLUENCE');
          if (existingCreds.length > 0) {
            await credentialApi.update(existingCreds[0].id, {
              provider: 'CONFLUENCE',
              label: 'Confluence PAT',
              token: confluencePat
            });
          } else {
            await credentialApi.create({
              provider: 'CONFLUENCE',
              label: 'Confluence PAT',
              token: confluencePat
            });
          }
        } catch (err) {
          console.warn('Confluence PAT update failed (non-critical):', err);
        }
      }

      // 3. Update GitLab PAT if changed
      if (gitlabPat.trim()) {
        try {
          localStorage.setItem('gitlab_pat', gitlabPat);
          localStorage.setItem('gitlab_username', username);

          const existingCreds = await credentialApi.getByProvider('GITLAB');
          if (existingCreds.length > 0) {
            await credentialApi.update(existingCreds[0].id, {
              provider: 'GITLAB',
              label: 'GitLab PAT',
              token: gitlabPat
            });
          } else {
            await credentialApi.create({
              provider: 'GITLAB',
              label: 'GitLab PAT',
              token: gitlabPat
            });
          }
        } catch (err) {
          console.warn('GitLab PAT update failed (non-critical):', err);
        }
      }

      // 4. Update ValueEdge PAT if changed
      if (valueedgePat.trim()) {
        try {
          localStorage.setItem('valueedge_pat', valueedgePat);
          localStorage.setItem('valueedge_username', username);

          const existingCreds = await credentialApi.getByProvider('VALUEEDGE');
          if (existingCreds.length > 0) {
            await credentialApi.update(existingCreds[0].id, {
              provider: 'VALUEEDGE',
              label: 'ValueEdge PAT',
              token: valueedgePat
            });
          } else {
            await credentialApi.create({
              provider: 'VALUEEDGE',
              label: 'ValueEdge PAT',
              token: valueedgePat
            });
          }
        } catch (err) {
          console.warn('ValueEdge PAT update failed (non-critical):', err);
        }
      }

      setSuccess('Profile updated successfully!');
      setTimeout(() => {
        setSuccess('');
        onClose();
      }, 1500);
    } catch (err) {
      console.error('Global save error:', err);
      setError('An unexpected error occurred. Please try again.');
    } finally {
      setIsSaving(false);
    }
  };

  const handleGuestModeSave = async () => {
    // Guest mode - update default admin profile so settings persist in DB
    console.log('Guest mode: Updating default admin profile');
    try {
      await authApi.updateProfile('admin', {
        displayName,
        role,
        customPersona
      });
      console.log('Guest mode: Updated admin profile in DB');

      if (confluencePat.trim()) {
        await authApi.updateConfluencePat('admin', confluencePat);
      }
    } catch (e) {
      console.warn('Failed to update admin profile in guest mode', e);
    }

    // Guest mode - just save PAT to localStorage if provided
    if (confluencePat.trim()) {
      localStorage.setItem('confluence_pat', confluencePat);
      localStorage.setItem('confluence_username', 'admin');
      console.log('Guest mode: Saved confluence_pat to localStorage');

      // Also try to save as credential if backend allows it without user context (unlikely but worth a try)
      try {
        await credentialApi.create({
          provider: 'CONFLUENCE',
          label: 'Confluence PAT',
          token: confluencePat
        });
      } catch (e) {
        console.warn('Guest mode: Could not save credential to backend', e);
      }
    }

    if (gitlabPat.trim()) {
      localStorage.setItem('gitlab_pat', gitlabPat);
      localStorage.setItem('gitlab_username', 'admin');
      console.log('Guest mode: Saved gitlab_pat to localStorage');

      try {
        await credentialApi.create({
          provider: 'GITLAB',
          label: 'GitLab PAT',
          token: gitlabPat
        });
      } catch (e) {
        console.warn('Guest mode: Could not save GitLab credential to backend', e);
      }
    }

    if (valueedgePat.trim()) {
      localStorage.setItem('valueedge_pat', valueedgePat);
      localStorage.setItem('valueedge_username', 'admin');
      console.log('Guest mode: Saved valueedge_pat to localStorage');

      try {
        await credentialApi.create({
          provider: 'VALUEEDGE',
          label: 'ValueEdge PAT',
          token: valueedgePat
        });
      } catch (e) {
        console.warn('Guest mode: Could not save ValueEdge credential to backend', e);
      }
    }
  };


  const handleCancel = () => {
    // Reset form to original values
    if (currentUser) {
      setDisplayName(currentUser.displayName || '');
      setRole(currentUser.role || '');
      setCustomPersona(currentUser.customPersona || '');
    }
    setConfluencePat('');
    setGitlabPat('');
    setValueedgePat('');
    setError('');
    setSuccess('');
    onClose();
  };

  const getRoleDescription = (selectedRole: string) => {
    const descriptions: Record<string, string> = {
      'DevOps Engineer': 'This sets the baseline technical depth and context for answers',
      'Frontend Developer': 'Focus on UI/UX, JavaScript frameworks, and client-side development',
      'Backend Engineer': 'Focus on server-side architecture, APIs, and system design',
      'QA Engineer': 'Focus on testing strategies, automation, and quality assurance',
      'Engineering Manager': 'Focus on high-level summaries and management perspectives',
      'Solutions Architect': 'Focus on code review, security, performance, and architectural decisions'
    };
    return descriptions[selectedRole] || '';
  };

  return (
    <div className="modal-backdrop" style={{
      position: 'fixed',
      top: 0,
      left: 0,
      right: 0,
      bottom: 0,
      backgroundColor: 'rgba(0,0,0,0.6)',
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'center',
      zIndex: 1000
    }}>
      <div className="modal-content" style={{
        backgroundColor: 'white',
        padding: 0,
        borderRadius: '16px',
        width: '90%',
        maxWidth: '600px',
        maxHeight: '90vh',
        overflow: 'hidden',
        boxShadow: '0 20px 60px rgba(0,0,0,0.3)'
      }}>
        {/* Header */}
        <div className="d-flex align-items-center justify-content-between p-4">
          <div className="d-flex align-items-center">
            <div
              className="rounded-circle d-flex align-items-center justify-content-center me-3"
              style={{
                width: '48px',
                height: '48px',
                background: 'linear-gradient(135deg, #0066CC 0%, #00A3E0 100%)',
                color: 'white',
                fontSize: '20px',
                boxShadow: '0 2px 8px rgba(0, 102, 204, 0.3)'
              }}
            >
              <i className="fas fa-user"></i>
            </div>
            <div>
              <h4 className="mb-1 fw-bold" style={{ color: '#003D7A' }}>Profile & Personalization</h4>
              <p className="mb-0 text-muted" style={{ fontSize: '14px' }}>Customize how DocuMind interacts with you.</p>
            </div>
          </div>
          <button
            type="button"
            onClick={handleCancel}
            style={{
              background: 'none',
              border: 'none',
              fontSize: '24px',
              color: '#6b7280',
              cursor: 'pointer',
              padding: '4px'
            }}
            aria-label="Close"
          >
            ×
          </button>
        </div>

        {/* Feedback Messages - Moved outside scrollable area for visibility */}
        <div className="px-4 pt-1">
          {error && (
            <div className="alert alert-danger mb-0 py-2" role="alert" style={{ fontSize: '14px' }}>
              <i className="fas fa-exclamation-circle me-2"></i>
              {error}
            </div>
          )}

          {success && (
            <div className="alert alert-success mb-0 py-2" role="alert" style={{ fontSize: '14px' }}>
              <i className="fas fa-check-circle me-2"></i>
              {success}
            </div>
          )}
        </div>

        {/* Body */}
        <div className="px-4 py-3" style={{ maxHeight: 'calc(90vh - 180px)', overflowY: 'auto' }}>
          {/* Step 1: Select Role */}
          <div className="mb-5">
            <div className="d-flex align-items-center mb-3">
              <div
                className="rounded-circle d-flex align-items-center justify-content-center me-3"
                style={{
                  width: '24px',
                  height: '24px',
                  backgroundColor: '#003D7A',
                  color: 'white',
                  fontSize: '12px',
                  fontWeight: 'bold'
                }}
              >
                1
              </div>
              <span style={{ fontSize: '14px', fontWeight: '600', color: '#003D7A', letterSpacing: '0.5px' }}>SELECT YOUR ROLE</span>
            </div>

            <div className="row g-3">
              {availableRoles.map((roleOption) => (
                <div key={roleOption} className="col-6">
                  <button
                    type="button"
                    className={`btn w-100 text-start p-3 ${role === roleOption ? 'btn-primary' : 'btn-outline-secondary'}`}
                    style={{
                      borderRadius: '12px',
                      border: role === roleOption ? '2px solid #0066CC' : '1px solid #d1d5db',
                      backgroundColor: role === roleOption ? '#0066CC' : 'white',
                      color: role === roleOption ? 'white' : '#003D7A',
                      fontWeight: '500',
                      fontSize: '14px',
                      position: 'relative',
                      transition: 'all 0.2s ease'
                    }}
                    onClick={() => setRole(roleOption)}
                  >
                    {roleOption}
                    {role === roleOption && (
                      <i className="fas fa-check position-absolute" style={{ top: '8px', right: '12px', fontSize: '16px' }}></i>
                    )}
                  </button>
                </div>
              ))}
            </div>

            {role && (
              <div className="mt-3 p-3" style={{ backgroundColor: '#f8fafc', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <small style={{ color: '#64748b', fontSize: '13px' }}>{getRoleDescription(role)}</small>
              </div>
            )}
          </div>

          {/* Step 2: Connect Data Sources */}
          <div className="mb-5">
            <div className="d-flex align-items-center mb-3">
              <div
                className="rounded-circle d-flex align-items-center justify-content-center me-3"
                style={{
                  width: '24px',
                  height: '24px',
                  backgroundColor: '#0066CC',
                  color: 'white',
                  fontSize: '12px',
                  fontWeight: 'bold'
                }}
              >
                <i className="fas fa-link" style={{ fontSize: '10px' }}></i>
              </div>
              <span style={{ fontSize: '14px', fontWeight: '600', color: '#003D7A', letterSpacing: '0.5px' }}>CONNECT DATA SOURCES</span>
            </div>

            <div className="mb-4">
              <label className="form-label" style={{ fontSize: '14px', fontWeight: '600', color: '#374151', marginBottom: '8px' }}>Confluence Personal Access Token (PAT)</label>
              <div style={{ position: 'relative' }}>
                <div style={{ position: 'absolute', left: '12px', top: '50%', transform: 'translateY(-50%)', color: '#9ca3af' }}>
                  <i className="fas fa-lock"></i>
                </div>
                <input
                  type="password"
                  className="form-control"
                  placeholder="Enter your Confluence PAT..."
                  value={confluencePat}
                  onChange={(e) => setConfluencePat(e.target.value)}
                  disabled={isSaving}
                  style={{
                    paddingLeft: '40px',
                    paddingRight: '60px',
                    height: '48px',
                    borderRadius: '8px',
                    border: '1px solid #d1d5db',
                    fontSize: '14px'
                  }}
                />
                <button
                  className="btn btn-link position-absolute"
                  type="button"
                  style={{
                    right: '8px',
                    top: '50%',
                    transform: 'translateY(-50%)',
                    fontSize: '12px',
                    color: '#0066CC',
                    textDecoration: 'none'
                  }}
                  onClick={() => setConfluencePat('')}
                >
                  Clear
                </button>
              </div>
              <small style={{ color: '#6b7280', fontSize: '12px' }}>Required for fetching private Confluence pages.</small>
            </div>

            <div className="mb-4">
              <label className="form-label" style={{ fontSize: '14px', fontWeight: '600', color: '#374151', marginBottom: '8px' }}>GitLab Personal Access Token (PAT)</label>
              <div style={{ position: 'relative' }}>
                <div style={{ position: 'absolute', left: '12px', top: '50%', transform: 'translateY(-50%)', color: '#9ca3af' }}>
                  <i className="fab fa-gitlab"></i>
                </div>
                <input
                  type="password"
                  className="form-control"
                  placeholder="Enter your GitLab PAT..."
                  value={gitlabPat}
                  onChange={(e) => setGitlabPat(e.target.value)}
                  disabled={isSaving}
                  style={{
                    paddingLeft: '40px',
                    paddingRight: '60px',
                    height: '48px',
                    borderRadius: '8px',
                    border: '1px solid #d1d5db',
                    fontSize: '14px'
                  }}
                />
                <button
                  className="btn btn-link position-absolute"
                  type="button"
                  style={{
                    right: '8px',
                    top: '50%',
                    transform: 'translateY(-50%)',
                    fontSize: '12px',
                    color: '#0066CC',
                    textDecoration: 'none'
                  }}
                  onClick={() => setGitlabPat('')}
                >
                  Clear
                </button>
              </div>
              <small style={{ color: '#6b7280', fontSize: '12px' }}>Required for fetching private GitLab repositories.</small>
            </div>

            <div className="mb-4">
              <label className="form-label" style={{ fontSize: '14px', fontWeight: '600', color: '#374151', marginBottom: '8px' }}>ValueEdge API Credentials</label>
              <div style={{ position: 'relative' }}>
                <div style={{ position: 'absolute', left: '12px', top: '50%', transform: 'translateY(-50%)', color: '#9ca3af' }}>
                  <i className="fas fa-lock"></i>
                </div>
                <input
                  type="password"
                  className="form-control"
                  placeholder="client_id:client_secret"
                  value={valueedgePat}
                  onChange={(e) => setValueedgePat(e.target.value)}
                  disabled={isSaving}
                  style={{
                    paddingLeft: '40px',
                    paddingRight: '60px',
                    height: '48px',
                    borderRadius: '8px',
                    border: '1px solid #d1d5db',
                    fontSize: '14px'
                  }}
                />
                <button
                  className="btn btn-link position-absolute"
                  type="button"
                  style={{
                    right: '8px',
                    top: '50%',
                    transform: 'translateY(-50%)',
                    fontSize: '12px',
                    color: '#0066CC',
                    textDecoration: 'none'
                  }}
                  onClick={() => setValueedgePat('')}
                >
                  Clear
                </button>
              </div>
              <small style={{ color: '#6b7280', fontSize: '12px' }}>Format: <code style={{ backgroundColor: '#f3f4f6', padding: '2px 4px', borderRadius: '4px' }}>client_id:client_secret</code> (colon-separated). Required for fetching ValueEdge tickets.</small>
            </div>
          </div>

          {/* Step 3: Custom Persona */}
          <div className="mb-4">
            <div className="d-flex align-items-center mb-3">
              <div
                className="rounded-circle d-flex align-items-center justify-content-center me-3"
                style={{
                  width: '24px',
                  height: '24px',
                  backgroundColor: '#00A3E0',
                  color: 'white',
                  fontSize: '12px',
                  fontWeight: 'bold'
                }}
              >
                <i className="fas fa-magic" style={{ fontSize: '10px' }}></i>
              </div>
              <span style={{ fontSize: '14px', fontWeight: '600', color: '#003D7A', letterSpacing: '0.5px' }}>CUSTOM PERSONA (OPTIONAL)</span>
            </div>

            <textarea
              className="form-control"
              rows={5}
              placeholder="e.g. I prefer bullet points over paragraphs. Always include the exact CLI command. Explain errors like I am 5 years old."
              value={customPersona}
              onChange={(e) => setCustomPersona(e.target.value)}
              disabled={isSaving}
              style={{
                borderRadius: '8px',
                border: '1px solid #d1d5db',
                fontSize: '14px',
                resize: 'vertical'
              }}
            />
          </div>
        </div>

        {/* Footer */}
        <div className="px-4 py-3" style={{ backgroundColor: '#f8fafc', borderTop: '1px solid #e2e8f0' }}>
          <div className="d-flex justify-content-end gap-3">
            <button
              type="button"
              className="btn"
              onClick={handleCancel}
              disabled={isSaving}
              style={{
                backgroundColor: 'transparent',
                border: 'none',
                color: '#6b7280',
                fontWeight: '500',
                padding: '8px 16px'
              }}
            >
              Cancel
            </button>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => {
                console.log('Save button clicked!');
                handleSave();
              }}
              disabled={isSaving}
              style={{
                background: 'linear-gradient(135deg, #0066CC 0%, #00A3E0 100%)',
                border: 'none',
                borderRadius: '8px',
                fontWeight: '600',
                padding: '10px 24px',
                boxShadow: '0 2px 4px rgba(0, 102, 204, 0.2)'
              }}
            >
              {isSaving ? (
                <>
                  <span className="spinner-border spinner-border-sm me-2" role="status" aria-hidden="true"></span>
                  Saving...
                </>
              ) : (
                'Save Profile'
              )}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};

export default ProfileModal;

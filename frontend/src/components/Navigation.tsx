import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { NavigationProps } from '../types';
import { useAuth } from '../contexts/AuthContext';
import LoginModal from './LoginModal';
import ProfileModal from './ProfileModal';

const Navigation: React.FC<NavigationProps> = ({ currentPage }) => {
  const { user, logout } = useAuth();
  const [showLoginModal, setShowLoginModal] = useState(false);
  const [showProfileModal, setShowProfileModal] = useState(false);

  const getTitle = () => {
    switch (currentPage) {
      case 'settings':
        return 'Settings';
      default:
        return 'DocuMind';
    }
  };

  const getInitials = (name?: string) => {
    if (!name) return 'U';
    return name.split(' ').map(n => n[0]).join('').substring(0, 2).toUpperCase();
  };

  return (
    <>
      <nav className="bg-dark text-white py-3">
        <div className="container d-flex justify-content-between align-items-center">
          <div className="d-flex justify-content-center align-items-center">
            <img src="/logo.png" alt="Logo" style={{ width: '60px', marginRight: '10px' }} />
            <h2 style={{ margin: 0 }}>{getTitle()}</h2>
          </div>
          <div className="d-flex gap-2 align-items-center">
            {currentPage !== 'home' && (
              <Link to="/" className="btn btn-outline-light btn-sm">
                <i className="fas fa-home"></i> Home
              </Link>
            )}
            {currentPage !== 'settings' && (
              <Link to="/settings" className="btn btn-outline-light btn-sm">
                <i className="fas fa-cog"></i> Settings
              </Link>
            )}
          </div>
        </div>
      </nav>

      {/* Modals - kept here but triggered from sidebar in Home.tsx */}
      <LoginModal isOpen={showLoginModal} onClose={() => setShowLoginModal(false)} />
      <ProfileModal isOpen={showProfileModal} onClose={() => setShowProfileModal(false)} user={user} />
    </>
  );
};

export default Navigation;

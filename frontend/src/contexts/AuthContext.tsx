import React, { createContext, useContext, useState, useEffect, ReactNode } from 'react';
import { authApi, UserProfile, LoginRequest } from '../services/api';

interface AuthContextType {
  user: UserProfile | null;
  token: string | null;
  login: (credentials: LoginRequest) => Promise<boolean>;
  logout: () => void;
  updateProfile: (updates: Partial<UserProfile>) => Promise<UserProfile | undefined>;
  setGuestUser: (profile: UserProfile) => void;
  isLoading: boolean;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (context === undefined) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};

interface AuthProviderProps {
  children: ReactNode;
}

export const AuthProvider: React.FC<AuthProviderProps> = ({ children }) => {
  const [user, setUser] = useState<UserProfile | null>(null);
  const [token, setToken] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(true);

  // Load saved auth state from localStorage on app start
  useEffect(() => {
    const savedToken = localStorage.getItem('auth_token');
    const savedUser = localStorage.getItem('auth_user');

    if (savedUser) {
      try {
        const parsedUser = JSON.parse(savedUser);
        setUser(parsedUser);

        if (savedToken) {
          setToken(savedToken);
        }
      } catch (error) {
        console.error('Error parsing saved user data:', error);
        localStorage.removeItem('auth_token');
        localStorage.removeItem('auth_user');
      }
    }
    setIsLoading(false);
  }, []);

  const login = async (credentials: LoginRequest): Promise<boolean> => {
    try {
      const response = await authApi.login(credentials);
      if (response.token && response.profile) {
        setToken(response.token);
        setUser(response.profile);

        // Save to localStorage
        localStorage.setItem('auth_token', response.token);
        localStorage.setItem('auth_user', JSON.stringify(response.profile));

        return true;
      }
      return false;
    } catch (error) {
      console.error('Login failed:', error);
      return false;
    }
  };

  const logout = () => {
    setUser(null);
    setToken(null);
    localStorage.removeItem('auth_token');
    localStorage.removeItem('auth_user');
  };

  const updateProfile = async (updates: Partial<UserProfile>): Promise<UserProfile | undefined> => {
    if (!user) return undefined;

    try {
      console.log('AuthContext: Updating profile with:', updates);
      const updatedProfile = await authApi.updateProfile(user.username, updates);
      console.log('AuthContext: Received updated profile from API:', updatedProfile);
      setUser(updatedProfile);
      localStorage.setItem('auth_user', JSON.stringify(updatedProfile));
      console.log('AuthContext: Updated user state and localStorage');
      return updatedProfile;
    } catch (error) {
      console.error('Profile update failed:', error);
      throw error;
    }
  };

  const setGuestUser = (profile: UserProfile) => {
    console.log('AuthContext: Setting guest user profile:', profile);
    setUser(profile);
    // Store in localStorage so it persists across page refreshes
    localStorage.setItem('auth_user', JSON.stringify(profile));
    console.log('AuthContext: Guest user profile updated in state and localStorage');
  };

  const value: AuthContextType = {
    user,
    token,
    login,
    logout,
    updateProfile,
    setGuestUser,
    isLoading
  };

  return (
    <AuthContext.Provider value={value}>
      {children}
    </AuthContext.Provider>
  );
};
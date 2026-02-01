import React from 'react';
import { LoadingSpinnerProps, AlertProps, CardProps } from '../types';

export const LoadingSpinner: React.FC<LoadingSpinnerProps> = ({ message = 'Loading...' }) => {
  return (
    <div className="text-center">
      <div className="spinner-border text-primary" role="status">
        <span className="visually-hidden">{message}</span>
      </div>
      <p className="mt-2">{message}</p>
    </div>
  );
};

export const Alert: React.FC<AlertProps> = ({ type, children, onClose }) => {
  return (
    <div className={`alert alert-${type} ${onClose ? 'alert-dismissible fade show' : ''}`} role="alert">
      {children}
      {onClose && (
        <button type="button" className="btn-close" onClick={onClose} aria-label="Close"></button>
      )}
    </div>
  );
};

export const Card: React.FC<CardProps> = ({ title, icon, bgColor = 'primary', children }) => {
  return (
    <div className="card mb-4">
      <div className={`card-header bg-${bgColor} text-white`}>
        <h4 className="mb-0">
          {icon && <i className={`fas fa-${icon}`}></i>} {title}
        </h4>
      </div>
      <div className="card-body">{children}</div>
    </div>
  );
};

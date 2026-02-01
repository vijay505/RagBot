import React from 'react';

interface DragDropOverlayProps {
  isDragging: boolean;
}

const DragDropOverlay: React.FC<DragDropOverlayProps> = ({ isDragging }) => {
  if (!isDragging) return null;

  return (
    <div style={{
      position: 'absolute',
      top: 0,
      left: 0,
      right: 0,
      bottom: 0,
      backgroundColor: 'rgba(99, 102, 241, 0.1)',
      border: '2px dashed #0066CC',
      zIndex: 100,
      display: 'flex',
      alignItems: 'center',
      justifyContent: 'center',
      pointerEvents: 'none'
    }}>
      <div style={{
        backgroundColor: 'white',
        padding: '20px',
        borderRadius: '12px',
        boxShadow: '0 4px 6px -1px rgba(0, 0, 0, 0.1)',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        gap: '10px'
      }}>
        <i className="fas fa-cloud-upload-alt" style={{ fontSize: '48px', color: '#0066CC' }}></i>
        <span style={{ fontSize: '18px', fontWeight: '600', color: '#4b5563' }}>Drop file to upload</span>
      </div>
    </div>
  );
};

export default DragDropOverlay;

import React, { useEffect, useState } from 'react';
import { ModelListResponse, confluenceApi } from '../services/api';

interface ModelSelectorProps {
    selectedModel: string;
    onModelChange: (model: string) => void;
}

const ModelSelector: React.FC<ModelSelectorProps> = ({ selectedModel, onModelChange }) => {
    const [models, setModels] = useState<string[]>([]);
    const [loading, setLoading] = useState(false);
    const [error, setError] = useState<string | null>(null);

    useEffect(() => {
        const fetchModels = async () => {
            setLoading(true);
            setError(null);
            try {
                const availableModels = await confluenceApi.getAvailableModels();
                setModels(availableModels);
            } catch (err) {
                console.error('Failed to fetch models:', err);
                setError('Failed to load models');
            } finally {
                setLoading(false);
            }
        };

        fetchModels();
    }, []);

    return (
        <div style={{ display: 'flex', alignItems: 'center', gap: '8px', marginBottom: '12px' }}>
            <label htmlFor="model-select" style={{ fontSize: '14px', fontWeight: 500, color: '#444' }}>
                AI Model:
            </label>
            <select
                id="model-select"
                value={selectedModel}
                onChange={(e) => onModelChange(e.target.value)}
                disabled={loading}
                style={{
                    padding: '4px 8px',
                    borderRadius: '4px',
                    border: '1px solid #ccc',
                    fontSize: '14px',
                    backgroundColor: '#fff',
                    cursor: loading ? 'not-allowed' : 'pointer',
                    minWidth: '150px'
                }}
            >
                <option value="">Default (Configured)</option>
                {models.map((model) => (
                    <option key={model} value={model}>
                        {model}
                    </option>
                ))}
            </select>
            {loading && <span style={{ fontSize: '12px', color: '#666' }}>Loading models...</span>}
            {error && <span style={{ fontSize: '12px', color: '#d32f2f' }}>{error}</span>}
        </div>
    );
};

export default ModelSelector;

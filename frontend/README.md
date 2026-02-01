# Confluence Knowledge Bot - React + TypeScript Frontend

Modern React + TypeScript frontend for the Confluence Knowledge Bot application with full type safety.

## 🚀 Quick Start

### Development Mode
```bash
npm install
npm start
```
Runs on http://localhost:3000 with hot-reload.

**Note**: Make sure Spring Boot backend is running on port 8080.

### Production Build
```bash
npm run build
```
Creates optimized build in the `build/` folder.

## 📁 Project Structure

```
src/
├── components/          # Reusable UI components
│   ├── Common.tsx      # Alert, Card, LoadingSpinner
│   └── Navigation.tsx  # Top navigation bar
├── pages/              # Main page components
│   ├── Home.tsx       # Main chatbot interface
│   └── Admin.tsx      # Admin dashboard
├── services/           # API communication
│   └── api.ts         # Axios-based API service with types
├── types/              # TypeScript definitions
│   └── index.ts       # Shared interfaces and types
├── App.tsx            # Main app with routing
├── App.css            # Global styles
├── index.tsx          # React entry point
├── index.css          # Base styles
└── react-app-env.d.ts # React type declarations
```

## 🔌 API Integration

The app communicates with Spring Boot backend via REST APIs:

- `POST /ask` - Submit questions
- `GET /admin/info` - Get store information
- `POST /admin/search` - Search embeddings
- `POST /admin/confluence/load-page` - Load Confluence pages
- `GET /admin/sample` - Get sample segments

## 🎨 UI Components

### Pages
- **Home** (`/`) - Main interface for asking questions
- **Admin** (`/admin`) - Dashboard for managing knowledge base

### Shared Components
- **Navigation** - Responsive navbar with routing
- **Card** - Styled container with header and icon
- **Alert** - Bootstrap alert wrapper
- **LoadingSpinner** - Loading indicator

## 🛠️ Technologies Used

- **React 18** - UI library
- **TypeScript 5.3** - Type-safe JavaScript
- **React Router 6** - Client-side routing
- **Axios** - HTTP client with typed responses
- **Bootstrap 5** - CSS framework
- **Font Awesome** - Icons

## 📝 Available Scripts

- `npm start` - Development server with hot-reload
- `npm run build` - Production build
- `npm test` - Run tests
- `npm run eject` - Eject from CRA (⚠️ irreversible)

## 🔧 Configuration

### Proxy (Development)
API requests are proxied to `http://localhost:8080` (see `package.json`).

### Environment Variables
Create `.env` file for custom configuration:
```env
REACT_APP_API_BASE_URL=http://localhost:8080
```

## 🌐 Browser Support

- Chrome (latest)
- Firefox (latest)
- Safari (latest)
- Edge (latest)

## 📦 Build Output

Production build is automatically copied to Spring Boot's `static/` folder during Maven build.

## 🐛 Troubleshooting

### Port Already in Use
```bash
PORT=3001 npm start
```

### CORS Issues
Ensure Spring Boot backend is running and proxy is configured correctly.

### Build Errors
```bash
rm -rf node_modules package-lock.json
npm install
```

## 📚 Learn More

- [React Documentation](https://react.dev)
- [React Router](https://reactrouter.com)
- [Bootstrap 5](https://getbootstrap.com)

---

For complete setup instructions, see `/REACT_SETUP.md` in the project root.

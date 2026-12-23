import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { StrictMode, Suspense, lazy } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, Link, Route, Routes } from 'react-router';
import { Layout } from './components/Layout';
import { Empty, buttonClass } from './components/ui';
import './index.css';
import { ApiError } from './lib/api';
import { Architecture } from './pages/Architecture';
import { Documents } from './pages/Documents';
import { Settings } from './pages/Settings';
import { UploadPage } from './pages/Upload';

// These two carry the chart and PDF libraries, so they load on demand.
const Dashboard = lazy(() => import('./pages/Dashboard'));
const DocumentDetails = lazy(() => import('./pages/DocumentDetails'));

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: (count, e) => count < 2 && !(e instanceof ApiError && e.status >= 400 && e.status < 500),
      staleTime: 2000,
    },
  },
});

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <QueryClientProvider client={queryClient}>
      <BrowserRouter>
        <Suspense fallback={<div className="skeleton m-8 h-40" />}>
          <Routes>
            <Route element={<Layout />}>
              <Route index element={<Dashboard />} />
              <Route path="upload" element={<UploadPage />} />
              <Route path="documents" element={<Documents />} />
              <Route path="documents/:id" element={<DocumentDetails />} />
              <Route path="architecture" element={<Architecture />} />
              <Route path="settings" element={<Settings />} />
              <Route path="*" element={
                <Empty title="Page not found" action={<Link className={buttonClass('primary')} to="/">Go to dashboard</Link>}>
                  The address may be mistyped, or the page may have moved.
                </Empty>} />
            </Route>
          </Routes>
        </Suspense>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
);

import { useQuery } from '@tanstack/react-query';
import { FileText, LayoutDashboard, Menu, Moon, Network, Settings, Sun, Upload, X } from 'lucide-react';
import { useEffect, useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router';
import { api } from '../lib/api';

const NAV = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard },
  { to: '/upload', label: 'Upload', icon: Upload },
  { to: '/documents', label: 'Documents', icon: FileText },
  { to: '/architecture', label: 'Architecture', icon: Network },
  { to: '/settings', label: 'Settings', icon: Settings },
];

function useTheme() {
  const [theme, setTheme] = useState(document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light');
  const toggle = () => {
    const next = theme === 'dark' ? 'light' : 'dark';
    document.documentElement.dataset.theme = next;
    try { localStorage.setItem('cloudarc-theme', next); } catch { /* storage blocked: the choice lasts until reload */ }
    setTheme(next);
  };
  return { theme, toggle };
}

function Logo() {
  return (
    <span className="flex items-center gap-2.5 text-base font-semibold tracking-tight">
      <svg width="24" height="24" viewBox="0 0 32 32" aria-hidden>
        <path d="M4 25a12 12 0 0 1 24 0" fill="none" stroke="var(--c-carbon)" strokeWidth="4" strokeLinecap="round" />
        <path d="M11 25a5 5 0 0 1 10 0" fill="none" stroke="var(--sheet-invoice)" strokeWidth="4" strokeLinecap="round" />
      </svg>
      CloudArc
    </span>
  );
}

export function Layout() {
  const { theme, toggle } = useTheme();
  const [open, setOpen] = useState(false);
  const { pathname } = useLocation();
  const config = useQuery({ queryKey: ['config'], queryFn: api.config, staleTime: Infinity });
  useEffect(() => {
    setOpen(false);
    window.scrollTo(0, 0);
  }, [pathname]);

  const mode = config.data?.runtime.mode;
  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[216px_1fr]">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:z-30 focus:m-2 focus:rounded focus:bg-panel focus:p-2">Skip to content</a>
      <aside className="sticky top-0 z-20 border-b border-line bg-panel lg:flex lg:h-dvh lg:flex-col lg:border-r lg:border-b-0">
        <div className="flex h-14 items-center justify-between px-4">
          <Logo />
          <button type="button" className="-mr-2 p-2 lg:hidden" aria-expanded={open} aria-controls="nav"
            aria-label={open ? 'Close menu' : 'Open menu'} onClick={() => setOpen(!open)}>
            {open ? <X size={20} /> : <Menu size={20} />}
          </button>
        </div>
        <div id="nav" className={`${open ? 'flex' : 'hidden'} flex-col px-2 pb-3 lg:flex lg:flex-1`}>
          <nav aria-label="Main" className="flex flex-col gap-0.5">
            {NAV.map(({ to, label, icon: Icon }) => (
              <NavLink key={to} to={to} end={to === '/'} className={({ isActive }) =>
                `flex min-h-10 items-center gap-3 rounded-md px-3 font-medium transition-colors ${isActive ? 'bg-carbon-wash text-carbon-strong' : 'text-soft hover:bg-sunken hover:text-ink'}`}>
                <Icon size={17} aria-hidden />{label}
              </NavLink>
            ))}
          </nav>
          <div className="mt-3 flex items-center justify-between border-t border-line px-3 pt-3 lg:mt-auto">
            <span className="text-soft">{mode === 'local' ? 'Local mode' : mode === 'aws' ? 'AWS mode' : config.isError ? 'Not connected' : '\u00a0'}</span>
            <button type="button" onClick={toggle} className="rounded-md p-2 text-soft hover:bg-sunken hover:text-ink"
              aria-label={theme === 'dark' ? 'Use light theme' : 'Use dark theme'}>
              {theme === 'dark' ? <Sun size={17} /> : <Moon size={17} />}
            </button>
          </div>
        </div>
      </aside>
      <main id="main" className="min-w-0 px-4 py-6 sm:px-6 lg:px-8 lg:py-7"><Outlet /></main>
    </div>
  );
}

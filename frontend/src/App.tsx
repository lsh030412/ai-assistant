import { NavLink, Route, Routes } from 'react-router';
import Agent from './pages/Agent';
import Alerts from './pages/Alerts';
import Approvals from './pages/Approvals';
import Ask from './pages/Ask';
import Calendar from './pages/Calendar';
import DocumentDetail from './pages/DocumentDetail';
import HealthStatus from './pages/HealthStatus';
import Inbox from './pages/Inbox';
import Placeholder from './pages/Placeholder';
import Settings from './pages/Settings';

const pages = [
  { path: '/', title: 'Inbox' },
  { path: '/approvals', title: 'Approvals' },
  { path: '/ask', title: 'Ask' },
  { path: '/agent', title: 'Agent' },
  { path: '/calendar', title: 'Calendar' },
  { path: '/alerts', title: 'Alerts' },
  { path: '/settings', title: 'Settings' },
];

export default function App() {
  return (
    <>
      <nav>
        {pages.map(({ path, title }) => (
          <NavLink key={path} to={path} end style={{ marginRight: 12 }}>
            {title}
          </NavLink>
        ))}
      </nav>
      <main>
        <Routes>
          <Route path="/" element={<Inbox />} />
          {pages
            .filter(({ path }) => !['/', '/approvals', '/ask', '/agent', '/calendar', '/alerts', '/settings'].includes(path))
            .map(({ path, title }) => (
              <Route key={path} path={path} element={<Placeholder title={title} />} />
            ))}
          <Route path="/approvals" element={<Approvals />} />
          <Route path="/ask" element={<Ask />} />
          <Route path="/agent" element={<Agent />} />
          <Route path="/calendar" element={<Calendar />} />
          <Route path="/alerts" element={<Alerts />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="/documents/:id" element={<DocumentDetail />} />
          <Route path="*" element={<h1>페이지를 찾을 수 없습니다</h1>} />
        </Routes>
      </main>
      <footer>
        <HealthStatus />
      </footer>
    </>
  );
}

import { useEffect, useState } from 'react';
import { Link, Route, Routes, useLocation } from 'react-router';
import {
  BellIcon,
  CalendarIcon,
  CircleCheckIcon,
  HouseIcon,
  InboxIcon,
  MessageCircleIcon,
  MessagesSquareIcon,
  ReceiptTextIcon,
  SettingsIcon,
} from 'lucide-react';
import { listApprovals } from './api/client';
import { useSession } from './session';
import Agent from './pages/Agent';
import Alerts from './pages/Alerts';
import Approvals from './pages/Approvals';
import Ask from './pages/Ask';
import Messenger from './pages/Messenger';
import Calendar from './pages/Calendar';
import DocumentDetail from './pages/DocumentDetail';
import Expenses from './pages/Expenses';
import HealthStatus from './pages/HealthStatus';
import Home from './pages/Home';
import Inbox from './pages/Inbox';
import Logs from './pages/Logs';
import Settings from './pages/Settings';
import Style from './pages/Style';
import SubTabs from './pages/SubTabs';

const MENU = [
  { path: '/', title: '홈', Icon: HouseIcon, also: [] },
  { path: '/chat', title: '메신저', Icon: MessagesSquareIcon, also: [] },
  { path: '/inbox', title: '받은 자료', Icon: InboxIcon, also: ['/documents'] },
  { path: '/approvals', title: '승인', Icon: CircleCheckIcon, also: [] },
  { path: '/calendar', title: '일정', Icon: CalendarIcon, also: [] },
  { path: '/expenses', title: '경비', Icon: ReceiptTextIcon, also: [] },
  { path: '/ask', title: '물어보기', Icon: MessageCircleIcon, also: ['/agent'] },
  { path: '/settings', title: '설정', Icon: SettingsIcon, also: ['/style', '/logs'] },
];

/** 메뉴 옆에 보일 승인 대기 수. 못 불러오면 표시하지 않는다. */
function usePendingCount(pathname: string) {
  const [count, setCount] = useState(0);
  useEffect(() => {
    let ignore = false;
    listApprovals().then(
      ({ items }) => !ignore && setCount(items.filter((item) => item.status === 'PENDING').length),
      () => !ignore && setCount(0),
    );
    return () => {
      ignore = true;
    };
  }, [pathname]);
  return count;
}

export default function App() {
  const { pathname } = useLocation();
  const pending = usePendingCount(pathname);
  const { user, signOut } = useSession();
  const under = (path: string) => pathname === path || pathname.startsWith(`${path}/`);

  return (
    <div className="shell">
      <div className="sidebar">
        <div className="brand">AI 비서</div>
        <nav className="menu" aria-label="주 메뉴">
          {MENU.map(({ path, title, Icon, also }) => {
            const active = (path === '/' ? pathname === '/' : under(path)) || also.some(under);
            return (
              <Link key={path} to={path} className={active ? 'active' : undefined} aria-current={active ? 'page' : undefined}>
                <Icon size={20} aria-hidden="true" />
                {title}
                {path === '/approvals' && pending > 0 && (
                  <span className="menu-count" aria-label={`대기 ${pending}건`}>
                    {pending}
                  </span>
                )}
              </Link>
            );
          })}
        </nav>
        <footer className="sidebar-foot">
          {user && (
            <p className="who">
              {user.name}{' '}
              <button type="button" onClick={signOut}>
                로그아웃
              </button>
            </p>
          )}
          <HealthStatus />
        </footer>
      </div>
      <main className="content">
        <div className="topbar">
          <Link to="/alerts" className="icon-link" aria-label="알림">
            <BellIcon size={20} aria-hidden="true" />
          </Link>
        </div>
        <SubTabs />
        <Routes>
          <Route path="/" element={<Home />} />
          <Route path="/chat" element={<Messenger />} />
          <Route path="/inbox" element={<Inbox />} />
          <Route path="/approvals" element={<Approvals />} />
          <Route path="/ask" element={<Ask />} />
          <Route path="/agent" element={<Agent />} />
          <Route path="/calendar" element={<Calendar />} />
          <Route path="/alerts" element={<Alerts />} />
          <Route path="/expenses" element={<Expenses />} />
          <Route path="/style" element={<Style />} />
          <Route path="/logs" element={<Logs />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="/documents/:id" element={<DocumentDetail />} />
          <Route path="*" element={<h1>페이지를 찾을 수 없습니다</h1>} />
        </Routes>
      </main>
    </div>
  );
}

import { NavLink, useLocation } from 'react-router';

const GROUPS = [
  [
    { path: '/ask', title: '질문' },
    { path: '/agent', title: '일 맡기기' },
  ],
  [
    { path: '/settings', title: '일반' },
    { path: '/style', title: '말투' },
    { path: '/logs', title: '전송 로그' },
  ],
];

/** 한 메뉴 안의 화면들을 오가는 위쪽 탭 */
export default function SubTabs() {
  const { pathname } = useLocation();
  const group = GROUPS.find((pages) => pages.some((page) => page.path === pathname));
  if (!group) return null;
  return (
    <nav className="subtabs" aria-label="하위 메뉴">
      {group.map(({ path, title }) => (
        <NavLink key={path} to={path}>
          {title}
        </NavLink>
      ))}
    </nav>
  );
}

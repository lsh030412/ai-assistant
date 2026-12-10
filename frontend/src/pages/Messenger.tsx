import { useCallback, useEffect, useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router';
import { PaperclipIcon } from 'lucide-react';
import {
  analyzeRoom,
  chatFileUrl,
  createRoom,
  listMessages,
  listRooms,
  listUsers,
  sendChatFile,
  sendMessage,
  type ChatMessage,
  type ChatRoom,
  type User,
} from '../api/client';
import { useSession } from '../session';
import './Messenger.css';

const text = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** 직원이 10명 안팎이라 웹소켓 없이 이 간격으로 새 메시지를 가져온다. */
const POLL_MS = 2000;

const isImage = (name: string) => /\.(png|jpe?g|gif)$/i.test(name);

const time = (iso: string) => new Date(iso).toLocaleTimeString('ko-KR', { hour: 'numeric', minute: '2-digit' });

export default function Messenger() {
  const { user } = useSession();
  const [rooms, setRooms] = useState<ChatRoom[]>([]);
  const [roomId, setRoomId] = useState<number | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [people, setPeople] = useState<User[]>([]);
  const [tab, setTab] = useState<'rooms' | 'people'>('rooms');
  const [picked, setPicked] = useState<number[]>([]);
  const [groupName, setGroupName] = useState('');

  const loadRooms = useCallback(
    () =>
      listRooms().then(
        ({ items }) => {
          setRooms(items);
          setRoomId((current) => current ?? items[0]?.id ?? null);
        },
        (failure: unknown) => setError(`채팅방을 불러오지 못했습니다: ${text(failure)}`),
      ),
    [],
  );

  useEffect(() => {
    void loadRooms();
    const timer = setInterval(() => void loadRooms(), POLL_MS * 2);
    return () => clearInterval(timer);
  }, [loadRooms]);

  const showPeople = async () => {
    setTab('people');
    setError(null);
    try {
      setPeople((await listUsers()).items.filter((person) => person.id !== user?.id));
    } catch (failure) {
      setError(text(failure));
    }
  };

  /** 한 명이고 이름이 없으면 1:1이고, 이미 있으면 그 방이 열린다. */
  const open = async (memberIds: number[], name: string) => {
    setError(null);
    try {
      const room = await createRoom(memberIds, name);
      setRoomId(room.id);
      setTab('rooms');
      setPicked([]);
      setGroupName('');
      await loadRooms();
    } catch (failure) {
      setError(text(failure));
    }
  };

  const toggle = (id: number) =>
    setPicked((now) => (now.includes(id) ? now.filter((other) => other !== id) : [...now, id]));

  const room = rooms.find((r) => r.id === roomId);

  return (
    <>
      <h1>메신저</h1>
      {error && <p role="alert">{error}</p>}
      <div className="chat">
        <div className="chat-rooms">
          <div className="chat-tabs">
            <button type="button" aria-pressed={tab === 'rooms'} onClick={() => setTab('rooms')}>
              대화
            </button>
            <button type="button" aria-pressed={tab === 'people'} onClick={() => void showPeople()}>
              직원
            </button>
          </div>
          {tab === 'rooms' ? (
            <ul>
              {rooms.map((r) => (
                <li key={r.id}>
                  <button type="button" aria-current={r.id === roomId} onClick={() => setRoomId(r.id)}>
                    {r.name}
                    {r.unread > 0 && r.id !== roomId && <span className="menu-count">{r.unread}</span>}
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <div className="chat-people">
              {people.length === 0 ? (
                <p className="hint">다른 직원이 없습니다. 설정에서 직원 계정을 추가하세요.</p>
              ) : (
                <p className="hint">이름을 누르면 1:1 대화, 여러 명을 체크하면 단체방을 만듭니다.</p>
              )}
              <ul>
                {people.map((person) => (
                  <li key={person.id}>
                    <input
                      type="checkbox"
                      aria-label={`${person.name} 선택`}
                      checked={picked.includes(person.id)}
                      onChange={() => toggle(person.id)}
                    />
                    <button type="button" onClick={() => void open([person.id], '')}>
                      {person.name}
                    </button>
                  </li>
                ))}
              </ul>
              {picked.length >= 2 && (
                <form
                  className="chat-new"
                  onSubmit={(event) => {
                    event.preventDefault();
                    void open(picked, groupName);
                  }}
                >
                  <input
                    value={groupName}
                    onChange={(e) => setGroupName(e.target.value)}
                    placeholder="단체방 이름"
                    aria-label="단체방 이름"
                  />
                  <button type="submit">{picked.length}명과 단체방 만들기</button>
                </form>
              )}
            </div>
          )}
        </div>
        {room && <Conversation key={room.id} room={room} myId={user?.id} />}
      </div>
    </>
  );
}

function Conversation({ room, myId }: { room: ChatRoom; myId?: number }) {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [draft, setDraft] = useState('');
  const [notice, setNotice] = useState<{ text: string; documentId?: number } | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [reload, setReload] = useState(0);
  const bottom = useRef<HTMLLIElement>(null);

  // 정리 여부 표시가 바뀌므로 새 메시지만이 아니라 마지막 200개를 다시 받는다.
  useEffect(() => {
    let ignore = false;
    const load = () =>
      listMessages(room.id, 0).then(
        ({ items }) => !ignore && setMessages(items),
        (failure: unknown) => !ignore && setError(`메시지를 불러오지 못했습니다: ${text(failure)}`),
      );
    void load();
    const timer = setInterval(() => void load(), POLL_MS);
    return () => {
      ignore = true;
      clearInterval(timer);
    };
  }, [room.id, reload]);

  const lastId = messages[messages.length - 1]?.id;
  useEffect(() => {
    bottom.current?.scrollIntoView?.({ block: 'nearest' });
  }, [lastId]);

  const send = async (event: FormEvent) => {
    event.preventDefault();
    const body = draft.trim();
    if (!body) return;
    setError(null);
    try {
      await sendMessage(room.id, body);
      setDraft('');
      setReload((n) => n + 1);
    } catch (failure) {
      setError(`보내지 못했습니다: ${text(failure)}`);
    }
  };

  const attach = async (event: ChangeEvent<HTMLInputElement>) => {
    const input = event.currentTarget;
    const file = input.files?.[0];
    if (!file) return;
    setError(null);
    try {
      await sendChatFile(room.id, file);
      setReload((n) => n + 1);
    } catch (failure) {
      setError(`파일을 올리지 못했습니다: ${text(failure)}`);
    } finally {
      input.value = '';
    }
  };

  const analyze = async () => {
    setError(null);
    setNotice(null);
    try {
      const result = await analyzeRoom(room.id);
      setNotice({ text: `메시지 ${result.messageCount}개를 AI가 정리하고 있습니다.`, documentId: result.documentId });
      setReload((n) => n + 1);
    } catch (failure) {
      setError(text(failure));
    }
  };

  const pending = messages.filter((m) => !m.documentId).length;

  return (
    <section className="chat-room" aria-label={room.name}>
      <header>
        <h2>{room.name}</h2>
        <button type="button" onClick={() => void analyze()} disabled={pending === 0}>
          지금 정리
        </button>
      </header>
      <p className="hint">
        {room.kind === 'DIRECT'
          ? '1:1 대화는 "지금 정리"를 누를 때만 AI가 정리합니다.'
          : '대화가 2분 동안 멈추면 AI가 정리해 받은 자료·승인에 올립니다.'}{' '}
        {room.kind === 'ALL' ? '여기서 나온 일정은 공유 일정이 됩니다.' : '정리한 내용과 일정은 이 방 사람만 봅니다.'}
      </p>
      <ul className="chat-messages">
        {messages.map((m, i) => (
          <li key={m.id} className={m.userId === myId ? 'mine' : undefined}>
            {m.userId !== myId && <strong>{m.userName}</strong>}
            {!m.file ? (
              <span className="bubble">{m.body}</span>
            ) : isImage(m.body) ? (
              <a className="chat-image" href={chatFileUrl(m.id)} target="_blank" rel="noreferrer">
                {/* 사진은 늦게 뜨므로, 뜬 뒤에 마지막 메시지면 다시 아래로 내린다. */}
                <img
                  src={chatFileUrl(m.id)}
                  alt={m.body}
                  onLoad={() => m.id === lastId && bottom.current?.scrollIntoView?.({ block: 'nearest' })}
                />
              </a>
            ) : (
              <a className="bubble" href={chatFileUrl(m.id)}>
                <PaperclipIcon size={14} aria-hidden="true" /> {m.body}
              </a>
            )}
            <small>{time(m.sentAt)}</small>
            {m.documentId && messages[i + 1]?.documentId !== m.documentId && (
              <Link className="chat-analyzed" to={`/documents/${m.documentId}`}>
                여기까지 AI 정리 보기
              </Link>
            )}
          </li>
        ))}
        <li ref={bottom} aria-hidden="true" />
      </ul>
      {notice && (
        <p role="status">
          {notice.text} <Link to={`/documents/${notice.documentId}`}>결과 보기</Link>
        </p>
      )}
      {error && <p role="alert">{error}</p>}
      <form className="chat-input" onSubmit={(event) => void send(event)}>
        <label className="chat-attach">
          <PaperclipIcon size={20} aria-hidden="true" />
          <input type="file" aria-label="사진·파일 올리기" onChange={(event) => void attach(event)} />
        </label>
        <input
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          maxLength={2000}
          aria-label="메시지"
          placeholder="메시지를 입력하세요"
        />
        <button type="submit" disabled={!draft.trim()}>
          보내기
        </button>
      </form>
    </section>
  );
}

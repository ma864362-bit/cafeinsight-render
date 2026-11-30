import { useState } from "react";
import { useMessagesController } from "../controllers/useMessagesController";

export default function MessagesPage({ account }) {
  const { stores, selectedId, setSelectedId, messages, error, busy, send } = useMessagesController(account);
  const [body, setBody] = useState("");
  const [kind, setKind] = useState("CHAT");
  const selected = stores.find(store => String(store.id) === selectedId);
  const isStaff = account.role === "STAFF";

  async function handleSend(event) {
    event.preventDefault();
    if (!body.trim()) return;
    if (await send(kind, body.trim())) { setBody(""); setKind("CHAT"); }
  }

  return <div className="messages-page">
    <div className="page-title"><div><span className="eyebrow">MESSAGES</span><h1>메시지</h1><p>{isStaff ? `${account.storeName}에서 관리자에게 건의하거나 대화할 수 있습니다.` : "각 매장 직원과 건의사항을 주고받을 수 있습니다."}</p></div></div>
    {error && <p className="message-error" role="alert">{error}</p>}
    <div className="message-layout">
      <section className="panel message-store-panel"><h2>{isStaff ? "내 매장" : "매장별 대화"}</h2>
        <div className="message-items">{stores.map(store => <button type="button" key={store.id}
          className={`message-preview ${selectedId === String(store.id) ? "selected" : ""}`}
          onClick={() => setSelectedId(String(store.id))}>
          <span><strong>{store.name}</strong>{store.unreadCount > 0 && <b className="message-unread">{store.unreadCount}</b>}</span>
          <small>{store.lastMessage}</small>
        </button>)}</div>
        {stores.length === 0 && <p className="message-empty">연결된 매장이 없습니다.</p>}
      </section>
      <section className="panel message-detail"><h2>{selected?.name || "매장을 선택하세요"}</h2>
        {selected && <><div className="message-thread" aria-live="polite">
          {messages.length === 0 && <p className="message-empty">아직 메시지가 없습니다. 첫 메시지를 보내보세요.</p>}
          {messages.map(message => <div key={message.id} className={`message-bubble ${message.senderRole === account.role ? "mine" : "theirs"}`}>
            <div><strong>{message.senderRole === "ADMIN" ? "관리자" : selected.name + " 직원"}</strong>
              {message.kind === "SUGGESTION" && <span className="message-kind">건의</span>}
              <time>{new Date(message.createdAt).toLocaleString("ko-KR")}</time></div>
            <p>{message.body}</p>
          </div>)}</div>
          <form className="message-compose" onSubmit={handleSend}>
            {isStaff && <label>메시지 유형 <select value={kind} onChange={event => setKind(event.target.value)}><option value="CHAT">대화</option><option value="SUGGESTION">건의</option></select></label>}
            <label htmlFor="message-body">{isStaff ? "관리자에게 보낼 내용" : "매장 직원에게 보낼 내용"}</label>
            <textarea id="message-body" value={body} onChange={event => setBody(event.target.value)} maxLength={2000} placeholder="내용을 입력하세요" />
            <div><small>{body.length}/2000</small><button type="submit" className="primary-action" disabled={busy || !body.trim()}>{busy ? "전송 중..." : "보내기"}</button></div>
          </form></>}
      </section>
    </div>
  </div>;
}

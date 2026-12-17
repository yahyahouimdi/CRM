import { useEffect, useState } from "react";
import { Link } from "react-router";
import { api, formatDate } from "../api";
import type { InAppNotification } from "../types";

/** Notifications in-app (notification-service, stockées dans Redis via Dapr). Rafraîchies toutes les 15 s. */
export function NotificationBell() {
  const [items, setItems] = useState<InAppNotification[]>([]);
  const [open, setOpen] = useState(false);

  const load = () => api<InAppNotification[]>("/notifications").then(setItems).catch(() => {});
  useEffect(() => {
    void load();
    const timer = setInterval(load, 15000);
    return () => clearInterval(timer);
  }, []);

  const unread = items.filter((n) => !n.read).length;
  const markRead = async (id: string) => {
    await api(`/notifications/${id}/read`, { method: "POST" });
    void load();
  };

  return (
    <div className="bell">
      <button className="link" aria-label={`Notifications, ${unread} non lues`} onClick={() => setOpen(!open)}>
        🔔 {unread > 0 && <span className="badge">{unread}</span>}
      </button>
      {open && (
        <div className="dropdown" role="dialog" aria-label="Notifications">
          {items.length === 0 && <p className="muted">Aucune notification</p>}
          {items.map((n) => (
            <div key={n.id} className={n.read ? "notif" : "notif unread"}>
              <Link to={n.link} onClick={() => setOpen(false)}><strong>{n.title}</strong></Link>
              <p>{n.message}</p>
              <small className="muted">{formatDate(n.createdAt)}</small>
              {!n.read && <button className="link small" onClick={() => markRead(n.id)}>Marquer comme lue</button>}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

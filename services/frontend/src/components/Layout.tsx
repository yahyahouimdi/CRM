import type { ReactNode } from "react";
import { NavLink } from "react-router";
import { useAuth } from "../auth";
import { NotificationBell } from "./NotificationBell";

const ROLE_LABELS = { ADMIN: "Administrateur", MANAGER: "Manager", COMMERCIAL: "Commercial" } as const;

export function Layout({ children }: { children: ReactNode }) {
  const { user, logout } = useAuth();
  return (
    <div className="shell">
      <header className="topbar">
        <span className="brand">CRM</span>
        <nav>
          <NavLink to="/" end>Tableau de bord</NavLink>
          <NavLink to="/customers">Clients</NavLink>
          <NavLink to="/leads">Leads</NavLink>
          <NavLink to="/opportunities">Pipeline</NavLink>
          <NavLink to="/activities">Activités</NavLink>
        </nav>
        <div className="topbar-right">
          <NotificationBell />
          <span className="muted">{user?.fullName} · {user && ROLE_LABELS[user.role]}</span>
          <button className="link" onClick={logout}>Déconnexion</button>
        </div>
      </header>
      <main className="content">{children}</main>
    </div>
  );
}

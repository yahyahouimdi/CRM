"""Modèles de messages (français). Aucun contenu sensible n'est journalisé."""
from __future__ import annotations

from typing import Any

from app.core.config import get_settings


def render(template: str, v: dict[str, Any]) -> tuple[str, str]:
    """Retourne (sujet, corps texte) d'un e-mail."""
    url = get_settings().frontend_url
    if template == "WELCOME":
        return ("Bienvenue sur le CRM",
                f"Bonjour {v.get('fullName', '')},\n\nVotre compte ({v.get('role', '')}) a été créé.\n"
                f"Connectez-vous sur {url}.\n\nL'équipe CRM")
    if template == "OPPORTUNITY_WON":
        return (f"Opportunité gagnée : {v.get('title', '')}",
                f"Bravo {v.get('fullName', '')} !\n\nL'opportunité « {v.get('title', '')} » avec "
                f"{v.get('customerName', 'le client')} est gagnée pour un montant de "
                f"{v.get('amount', '?')} {v.get('currency', 'TND')}.\n"
                f"Une tâche de lancement a été créée.\n\n{url}/opportunities")
    if template == "TASK_DUE":
        return (f"Échéance proche : {v.get('title', '')}",
                f"Bonjour {v.get('fullName', '')},\n\nL'activité « {v.get('title', '')} » arrive à échéance "
                f"le {v.get('dueAt', '?')}.\n\n{url}/activities")
    raise ValueError(f"Modèle inconnu : {template}")


def inapp_text(template: str, v: dict[str, Any]) -> tuple[str, str, str]:
    """Retourne (titre, message, lien) d'une notification in-app."""
    if template == "WELCOME":
        return "Bienvenue !", "Votre compte CRM est prêt.", "/"
    if template == "OPPORTUNITY_WON":
        return ("Opportunité gagnée", f"« {v.get('title', '')} » : {v.get('amount', '?')} {v.get('currency', 'TND')}",
                "/opportunities")
    if template == "TASK_DUE":
        return "Échéance proche", f"« {v.get('title', '')} » arrive à échéance", "/activities"
    raise ValueError(f"Modèle inconnu : {template}")

"""Données de démonstration (clients 1..5, opportunités 1..7, commerciaux 3 et 4).

Une tâche arrive à échéance dans 30 minutes : le rappel crm.activity.task-due part au
démarrage, ce qui déclenche un e-mail visible dans Mailpit.

Revision ID: 0002
"""
from alembic import op

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute("""
        INSERT INTO activities (type, subject, description, due_at, customer_id, opportunity_id, owner_id, completed) VALUES
        ('TASK',    'Envoyer la proposition révisée', 'Inclure l''option haute disponibilité', now() + interval '30 minutes', 1, 1, 3, false),
        ('CALL',    'Appel de suivi', 'Valider le budget avec le DG', now() + interval '2 days', 2, 2, 3, false),
        ('MEETING', 'Démonstration de la solution', 'Salle de réunion du client', now() + interval '5 days', 4, 4, 4, false),
        ('NOTE',    'Compte rendu du premier rendez-vous', 'Client intéressé par une offre packagée', NULL, 3, 3, 4, false),
        ('TASK',    'Préparer le contrat', NULL, now() - interval '3 days', 3, 3, 4, true)
    """)


def downgrade() -> None:
    op.execute("DELETE FROM activities")

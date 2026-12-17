// Types des réponses des microservices (DTO exposés par leurs API REST /api/v1)
export type Role = "ADMIN" | "MANAGER" | "COMMERCIAL";
export type Stage = "NEW" | "QUALIFIED" | "PROPOSAL" | "NEGOTIATION" | "WON" | "LOST";

export interface User { id: number; email: string; fullName: string; role: Role; active: boolean }
export interface TokenResponse { accessToken: string; tokenType: string; expiresIn: number; user: User }

export interface Customer {
  id: number; name: string; industry?: string; website?: string; email?: string; phone?: string;
  address?: string; city?: string; country?: string; ownerId: number; contactCount: number;
}
export interface Contact {
  id: number; customerId: number; firstName: string; lastName: string; email?: string; phone?: string; jobTitle?: string;
}
export interface Page<T> { content: T[]; page: number; size: number; totalElements: number; totalPages: number }

export interface Opportunity {
  id: number; title: string; customerId: number; customerName: string; amount: number; currency: string;
  stage: Stage; expectedCloseDate?: string; ownerId: number; lostReason?: string;
}
export interface Lead {
  id: number; title: string; companyName?: string; contactName?: string; source: string;
  status: "NEW" | "CONVERTED" | "DISQUALIFIED"; ownerId: number; createdAt: string;
}
export interface Activity {
  id: number; type: "TASK" | "CALL" | "MEETING" | "NOTE"; subject: string; description?: string;
  dueAt?: string; completed: boolean; customerId?: number; opportunityId?: number; ownerId: number;
}
export interface InAppNotification { id: string; title: string; message: string; link: string; read: boolean; createdAt: string }

export interface StageStat { stage: Stage; count: number; amount: number }
export interface OwnerActivity {
  ownerId: number; ownerName: string; leads: number; openOpportunities: number; opportunitiesWon: number;
  wonAmount: number; tasksDue: number;
}
export interface Dashboard {
  wonRevenue: number; wonCount: number; lostCount: number; conversionRate: number; openPipelineAmount: number;
  opportunitiesByStage: StageStat[]; activityByOwner: OwnerActivity[]; customersCount: number; leadsCount: number;
  currency: string; generatedAt: string; cached: boolean;
}

export const STAGES: Stage[] = ["NEW", "QUALIFIED", "PROPOSAL", "NEGOTIATION", "WON", "LOST"];
export const STAGE_LABELS: Record<Stage, string> = {
  NEW: "Nouveau", QUALIFIED: "Qualifié", PROPOSAL: "Proposition", NEGOTIATION: "Négociation", WON: "Gagné", LOST: "Perdu",
};

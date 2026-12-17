package tn.enit.crm.auth.domain;

/** Rôles du CRM, repris dans la claim {@code roles} du JWT et dans les AuthorizationPolicy Istio. */
public enum Role {
    ADMIN,
    MANAGER,
    COMMERCIAL
}

package com.globalunderscore.gupay.security;

import java.util.Set;

/**
 * The GU administrator behind an admin API call: JWT subject, display name, GU Pay roles and client address.
 * The subject is what four-eyes rules compare (requester ≠ approver).
 */
public record AdminActor(String subject, String name, Set<String> roles, String clientIp) {

    public AdminActor {
        roles = Set.copyOf(roles);
    }

    public boolean has(String role) {
        return roles.contains(role);
    }

    /** Value stored in "requested_by", "approved_by"... */
    public String ref() {
        return "admin:" + subject;
    }
}

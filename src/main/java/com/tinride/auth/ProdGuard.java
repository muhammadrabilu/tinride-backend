package com.tinride.auth;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Refuses to start prod with a fixed login code: anyone could log in as anyone. */
@Component
@Profile("prod")
public class ProdGuard {

    public ProdGuard(AuthProperties properties) {
        if (properties.devCode() != null) {
            throw new IllegalStateException("tinride.auth.dev-code is set in the prod profile. Remove it: in prod, codes must be sent.");
        }
    }
}

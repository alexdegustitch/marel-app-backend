package com.aleksandarparipovic.marel_app.user.dto;

import java.util.List;

/**
 * Whether an account may be deleted outright, said before the dialog asks
 * anything.
 *
 * @param deletable true when {@code blockers} is empty
 * @param blockers  one sentence per area where the account left a trace, in
 *                  Serbian, ready to print. An account with any trace is
 *                  archived instead.
 */
public record UserDeletePreview(
        boolean deletable,
        List<String> blockers
) {
}

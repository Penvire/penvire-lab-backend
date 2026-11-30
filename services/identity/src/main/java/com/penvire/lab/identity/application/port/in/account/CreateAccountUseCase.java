package com.penvire.lab.identity.application.port.in.account;

import com.penvire.lab.identity.domain.account.Account;
import com.penvire.lab.identity.domain.account.Email;
import com.penvire.lab.identity.domain.account.Username;

/**
 * Internal use case (invitation redemption only; no caller authorization check). Do not expose
 * directly on a user-facing REST endpoint.
 */
public interface CreateAccountUseCase {
  Account create(Email email, Username username, String rawPassword);
}

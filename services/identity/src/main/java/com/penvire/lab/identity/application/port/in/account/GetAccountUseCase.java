package com.penvire.lab.identity.application.port.in.account;

import com.penvire.lab.identity.domain.account.Account;
import java.util.Optional;
import java.util.UUID;

/**
 * User-facing, authenticated account lookup. Requires scope {@code account:read} and either caller
 * matching {@code accountId} or OpenFGA permission {@code platform:global#account_read}.
 */
public interface GetAccountUseCase {
  Optional<Account> getById(UUID accountId);
}

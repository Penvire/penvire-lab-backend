package com.penvire.lab.identity.application.port.in.account;

import com.penvire.lab.identity.domain.account.Account;
import java.util.UUID;

/**
 * User-facing, authenticated account status management. Requires scope {@code account:write} and
 * OpenFGA permission {@code platform:global#account_set_status}.
 */
public interface ChangeAccountStatusUseCase {
  Account enable(UUID accountId);

  Account disable(UUID accountId);
}

package com.penvire.lab.identity.application.port.in.account;

import java.util.UUID;

/**
 * User-facing, authenticated self-service password change. Requires scope {@code account:write} and
 * caller matching {@code accountId} (no OpenFGA check per ADR 0010).
 */
public interface ChangePasswordUseCase {
  void changePassword(UUID accountId, String currentPassword, String newPassword);
}

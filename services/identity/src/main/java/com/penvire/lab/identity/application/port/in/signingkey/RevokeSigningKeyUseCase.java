package com.penvire.lab.identity.application.port.in.signingkey;

import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;

/**
 * User-facing, authenticated signing-key revocation. Requires scope {@code signing-key:revoke} and
 * OpenFGA permission {@code platform:global#revoke_signing_key}.
 */
public interface RevokeSigningKeyUseCase {
  void revoke(SigningKeyAlgorithm algorithm);
}

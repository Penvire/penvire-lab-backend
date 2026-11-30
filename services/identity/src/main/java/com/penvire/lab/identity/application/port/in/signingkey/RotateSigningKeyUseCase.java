package com.penvire.lab.identity.application.port.in.signingkey;

/**
 * Internal startup and scheduled signing-key rotation (unauthenticated). Do not expose on a
 * user-facing REST endpoint.
 */
public interface RotateSigningKeyUseCase {
  void rotate();
}

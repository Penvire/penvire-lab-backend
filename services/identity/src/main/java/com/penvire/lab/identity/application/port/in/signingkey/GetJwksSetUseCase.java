package com.penvire.lab.identity.application.port.in.signingkey;

import com.penvire.lab.identity.domain.signingkey.SigningKey;
import java.util.List;

/** User-facing, public JWKS read ({@code /.well-known/jwks.json}). Requires no authentication. */
public interface GetJwksSetUseCase {
  List<SigningKey> getJwksSet();
}

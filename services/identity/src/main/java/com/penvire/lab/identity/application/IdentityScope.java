package com.penvire.lab.identity.application;

import com.penvire.lab.security.authorization.Scope;

public enum IdentityScope implements Scope {
  ACCOUNT_READ("account:read"),
  ACCOUNT_WRITE("account:write"),
  SIGNING_KEY_REVOKE("signing-key:revoke");

  private final String value;

  IdentityScope(String value) {
    this.value = value;
  }

  @Override
  public String value() {
    return value;
  }
}

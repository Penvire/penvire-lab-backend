package com.penvire.lab.identity.adapter.out.persistence.entity.client;

import com.penvire.lab.identity.domain.signingkey.SigningKeyAlgorithm;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A registered OAuth client as stored; the lists are PostgreSQL {@code text[]} columns. */
@Getter
@Setter
@Entity
@Table(name = "oauth_clients")
@SuppressWarnings("NullAway.Init")
public class OAuthClientEntity {

  @Id
  @Column(name = "client_id", nullable = false, updatable = false)
  private String clientId;

  /** Stored verbatim: redirect URIs match exactly, without normalization. */
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "redirect_uris", nullable = false)
  private String[] redirectUris;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "allowed_scopes", nullable = false)
  private String[] allowedScopes;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "allowed_audiences", nullable = false)
  private String[] allowedAudiences;

  @Enumerated(EnumType.STRING)
  @Column(name = "id_token_algorithm", nullable = false)
  private SigningKeyAlgorithm idTokenAlgorithm;

  @Enumerated(EnumType.STRING)
  @Column(name = "access_token_algorithm", nullable = false)
  private SigningKeyAlgorithm accessTokenAlgorithm;
}

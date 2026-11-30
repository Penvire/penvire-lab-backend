package com.penvire.lab.identity.adapter.out.persistence.adapter.client;

import com.penvire.lab.identity.adapter.out.persistence.entity.client.OAuthClientEntity;
import com.penvire.lab.identity.adapter.out.persistence.entity.client.OAuthClientEntityRepository;
import com.penvire.lab.identity.adapter.out.persistence.mapper.client.OAuthClientPersistenceMapper;
import com.penvire.lab.identity.application.port.out.client.OAuthClientPersistencePort;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.persistence.DomainRepository;
import com.penvire.lab.persistence.EntityMapper;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.util.Optional;

@ApplicationScoped
public class OAuthClientJpaPersistenceAdapter
    extends DomainRepository<OAuthClient, OAuthClientEntity, String>
    implements OAuthClientPersistencePort {

  private final OAuthClientEntityRepository entities;
  private final OAuthClientPersistenceMapper mapper;

  public OAuthClientJpaPersistenceAdapter(
      OAuthClientEntityRepository entities, OAuthClientPersistenceMapper mapper) {
    this.entities = entities;
    this.mapper = mapper;
  }

  @Override
  @Transactional(Transactional.TxType.MANDATORY)
  public Optional<OAuthClient> findByClientId(String clientId) {
    return findById(clientId);
  }

  @Override
  protected PanacheRepositoryBase<OAuthClientEntity, String> entities() {
    return entities;
  }

  @Override
  protected EntityMapper<OAuthClient, OAuthClientEntity> mapper() {
    return mapper;
  }

  @Override
  protected String idOf(OAuthClient domain) {
    return domain.clientId();
  }
}

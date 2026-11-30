package com.penvire.lab.identity.adapter.out.persistence.entity.client;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class OAuthClientEntityRepository
    implements PanacheRepositoryBase<OAuthClientEntity, String> {}

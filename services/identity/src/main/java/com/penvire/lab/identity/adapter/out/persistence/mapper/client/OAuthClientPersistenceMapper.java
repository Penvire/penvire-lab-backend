package com.penvire.lab.identity.adapter.out.persistence.mapper.client;

import com.penvire.lab.identity.adapter.out.persistence.entity.client.OAuthClientEntity;
import com.penvire.lab.identity.domain.client.OAuthClient;
import com.penvire.lab.persistence.EntityMapper;
import java.util.Set;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "jakarta-cdi")
public interface OAuthClientPersistenceMapper extends EntityMapper<OAuthClient, OAuthClientEntity> {

  @Override
  OAuthClientEntity toEntity(OAuthClient domain);

  @Override
  OAuthClient toDomain(OAuthClientEntity entity);

  @Override
  @BeanMapping(ignoreByDefault = true)
  @Mapping(target = "redirectUris", source = "redirectUris")
  @Mapping(target = "allowedScopes", source = "allowedScopes")
  @Mapping(target = "allowedAudiences", source = "allowedAudiences")
  @Mapping(target = "idTokenAlgorithm", source = "idTokenAlgorithm")
  @Mapping(target = "accessTokenAlgorithm", source = "accessTokenAlgorithm")
  void updateEntity(OAuthClient domain, @MappingTarget OAuthClientEntity entity);

  default String[] toArray(Set<String> values) {
    return values.stream().sorted().toArray(String[]::new);
  }

  default Set<String> toSet(String[] values) {
    return Set.of(values);
  }
}

package com.penvire.lab.persistence;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.UUID;

@ApplicationScoped
class TestItemRepository extends DomainEntityRepository<TestItem, TestItemEntity, UUID> {

  private final Entities entities;
  private final TestItemMapper mapper;

  @Inject
  TestItemRepository(Entities entities, TestItemMapper mapper) {
    this.entities = entities;
    this.mapper = mapper;
  }

  @Override
  protected PanacheRepositoryBase<TestItemEntity, UUID> entities() {
    return entities;
  }

  @Override
  protected DomainEntityMapper<TestItem, TestItemEntity> mapper() {
    return mapper;
  }

  @Override
  protected UUID idOf(TestItem domain) {
    return domain.id();
  }

  @ApplicationScoped
  static class Entities implements PanacheRepositoryBase<TestItemEntity, UUID> {}
}

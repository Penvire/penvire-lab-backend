package com.penvire.lab.persistence;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
class TestItemMapper implements DomainEntityMapper<TestItem, TestItemEntity> {

  @Override
  public TestItemEntity toEntity(TestItem domain) {
    return new TestItemEntity(domain.id(), domain.name());
  }

  @Override
  public TestItem toDomain(TestItemEntity entity) {
    return new TestItem(entity.id, entity.name);
  }

  @Override
  public void updateEntity(TestItem domain, TestItemEntity entity) {
    entity.name = domain.name();
  }
}

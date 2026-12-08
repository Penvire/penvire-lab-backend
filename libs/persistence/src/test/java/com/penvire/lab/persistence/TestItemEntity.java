package com.penvire.lab.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "test_item")
@SuppressWarnings("NullAway.Init")
class TestItemEntity {

  @Id UUID id;

  String name;

  TestItemEntity() {}

  TestItemEntity(UUID id, String name) {
    this.id = id;
    this.name = name;
  }
}

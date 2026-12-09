package com.penvire.lab.event;

import org.apache.avro.Schema;

/** One shipped revision of an Avro event schema from a contract package (ADR 0004). */
public record SchemaRevision(Schema schema, int revision) {

  public SchemaRevision {
    if (revision < 1) {
      throw new IllegalArgumentException("revision must be positive: " + revision);
    }
  }

  public DataSchema dataSchema() {
    return new DataSchema(schema.getFullName(), revision);
  }
}

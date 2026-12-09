package com.penvire.lab.audit;

import io.quarkus.security.ForbiddenException;
import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

@ApplicationScoped
public class WidgetService {

  private final EntityManager entityManager;
  private final AuditScope audit;
  private final WidgetPartService parts;

  WidgetService(EntityManager entityManager, AuditScope audit, WidgetPartService parts) {
    this.entityManager = entityManager;
    this.audit = audit;
    this.parts = parts;
  }

  @Audited("widget.widget.create")
  @Transactional
  public void create(UUID id) {
    insert(id);
    audit.target(id.toString());
  }

  @Audited("widget.widget.create")
  @Transactional
  public void createInTenant(UUID id, String tenantId) {
    insert(id);
    audit.target(id.toString());
    audit.tenant(tenantId);
  }

  @Audited(
      value = "widget.widget.create",
      deniedOn = WidgetRefusedException.class,
      failedOn = Exception.class)
  @Transactional
  public void createAndFail(UUID id, RuntimeException failure) {
    insert(id);
    audit.target(id.toString());
    throw failure;
  }

  @Audited(value = "widget.widget.create", deniedOn = WidgetRefusedException.class)
  @Transactional
  public void refuseBeforeCreating(RuntimeException refusal) {
    throw refusal;
  }

  @Audited(value = "widget.widget.create", deniedOn = WidgetRefusedException.class)
  @Transactional
  public void refuseBeforeCreatingInTenant(String tenantId, RuntimeException refusal) {
    audit.tenant(tenantId);
    throw refusal;
  }

  @Audited("widget.widget.create")
  @Transactional
  public void createAndFailWithDefaults(UUID id, RuntimeException failure) {
    insert(id);
    audit.target(id.toString());
    throw failure;
  }

  @Audited(
      value = "widget.widget.update",
      deniedOn = WidgetRefusedException.class,
      failedOn = WidgetUnavailableException.class)
  @Transactional
  public void updateAndFail(UUID id, RuntimeException failure) {
    insert(id);
    audit.target(id.toString());
    throw failure;
  }

  @Audited(
      value = "widget.widget.update",
      deniedOn = WidgetRefusedException.class,
      failedOn = {})
  @Transactional
  public void updateAndFailRecordingRefusalsOnly(UUID id, RuntimeException failure) {
    insert(id);
    audit.target(id.toString());
    throw failure;
  }

  @Audited(
      value = "widget.widget.update",
      deniedOn = WidgetRefusedException.class,
      failedOn = RuntimeException.class)
  @Transactional
  public void updateAndFailWithOverlappingLists(UUID id, RuntimeException failure) {
    insert(id);
    audit.target(id.toString());
    throw failure;
  }

  @Audited(
      value = "widget.widget.update",
      deniedOn = WidgetRefusedException.class,
      failedOn = WidgetRefusedException.class)
  @Transactional
  public void updateWithConflictingLists(UUID id) {
    insert(id);
    audit.target(id.toString());
  }

  @Audited(value = "widget.widget.delete", deniedOn = ForbiddenException.class)
  @RolesAllowed("admin")
  @Transactional
  public void deleteAsAdmin(UUID id) {
    audit.target(id.toString());
  }

  @Audited("widget.widget.delete")
  @RolesAllowed("admin")
  @Transactional
  public void deleteAsAdminWithDefaults(UUID id) {
    audit.target(id.toString());
  }

  @Audited("widget.widget.create")
  @Transactional
  public void createAs(UUID id, AuditActor actor) {
    createAs(id, actor, null);
  }

  @Audited("widget.widget.create")
  @Transactional
  public void createAs(UUID id, AuditActor actor, @Nullable String tenantId) {
    insert(id);
    audit.target(id.toString());
    audit.actor(actor);
    if (tenantId != null) {
      audit.tenant(tenantId);
    }
  }

  @Audited("widget.widget.create")
  @Transactional
  public void createWithPart(UUID id, UUID partId) {
    insert(id);
    parts.attach(partId);
    audit.target(id.toString());
  }

  @Audited("widget.widget.read")
  public void readWithoutTransaction(UUID id) {
    audit.target(id.toString());
  }

  @Audited("gadget.widget.create")
  @Transactional
  public void createWithForeignAction(UUID id) {
    insert(id);
    audit.target(id.toString());
  }

  @Audited("widget.create")
  @Transactional
  public void createWithMalformedAction(UUID id) {
    insert(id);
    audit.target(id.toString());
  }

  private void insert(UUID id) {
    entityManager
        .createNativeQuery("INSERT INTO widget (id) VALUES (:id)")
        .setParameter("id", id)
        .executeUpdate();
  }
}

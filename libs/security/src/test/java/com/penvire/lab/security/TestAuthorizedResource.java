package com.penvire.lab.security;

import com.penvire.lab.fga.schema.PlatformPermission;
import com.penvire.lab.fga.schema.PlatformResource;
import com.penvire.lab.security.authorization.Authorizer;
import com.penvire.lab.security.authorization.Scope;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.util.UUID;

@Path("/test/authz")
@Produces(MediaType.TEXT_PLAIN)
public class TestAuthorizedResource {

  private static final Scope ACCOUNT_READ = Scope.of("account:read");
  private static final Scope ACCOUNT_WRITE = Scope.of("account:write");
  private static final PlatformResource PLATFORM_GLOBAL = PlatformResource.of("global");

  @Inject Authorizer authorizer;

  @GET
  @Path("/accounts/{id}")
  public String readAccount(@PathParam("id") UUID id) {
    authorizer.requireSelfOrPermission(
        id, ACCOUNT_READ, PlatformPermission.ACCOUNT_READ, PLATFORM_GLOBAL);
    return "read:" + id;
  }

  @POST
  @Path("/accounts/{id}/status")
  public String setAccountStatus(@PathParam("id") UUID id) {
    authorizer.requirePermission(
        ACCOUNT_WRITE, PlatformPermission.ACCOUNT_SET_STATUS, PLATFORM_GLOBAL);
    return "status:" + id;
  }

  @POST
  @Path("/accounts/{id}/password")
  public String changePassword(@PathParam("id") UUID id) {
    authorizer.requireSelf(id, ACCOUNT_WRITE);
    return "password:" + id;
  }
}

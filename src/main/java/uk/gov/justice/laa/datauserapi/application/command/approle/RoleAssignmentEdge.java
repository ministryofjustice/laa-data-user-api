package uk.gov.justice.laa.datauserapi.application.command.approle;

import java.util.UUID;

/** One edge of the role assignment graph: {@code assigningRoleId} may assign {@code assignableRoleId}. */
public record RoleAssignmentEdge(UUID assigningRoleId, UUID assignableRoleId) {}

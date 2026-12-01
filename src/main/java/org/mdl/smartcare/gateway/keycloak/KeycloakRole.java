package org.mdl.smartcare.gateway.keycloak;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Map;

/**
 * A Keycloak realm role, as the Keycloak Admin REST API sends it.
 *
 * <p>Only the fields the gateway needs are kept. Keycloak ignores the other fields of a role when
 * the gateway updates it, so they do not change.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record KeycloakRole(
    String name, String description, Map<String, List<String>> attributes) {

  /** A new role with a name and a description. */
  public static KeycloakRole of(String name, String description) {
    return new KeycloakRole(name, description, null);
  }

  /** The same role with another description. */
  public KeycloakRole withDescription(String newDescription) {
    return new KeycloakRole(name, newDescription, attributes);
  }
}

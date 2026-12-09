package uk.gov.justice.laa.datauserapi.security.opa;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.authorization")
public record OpaAuthorizationProperties(boolean opaEnabled) {
}

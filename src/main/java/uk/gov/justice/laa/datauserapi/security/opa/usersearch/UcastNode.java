package uk.gov.justice.laa.datauserapi.security.opa.usersearch;

import java.util.List;

/**
 * Minimal Java model of the UCAST (Universal Conditional AST) JSON returned by OPA's
 * {@code POST /v1/compile/filters/<rule>} Compile API. Only the two node shapes used by that
 * API are represented: a boolean {@link Compound} of child nodes, and a leaf {@link Field}
 * comparison. See <a href="https://www.openpolicyagent.org/docs/latest/ucast/">OPA UCAST docs</a>.
 */
public sealed interface UcastNode {

    record Compound(String operator, List<UcastNode> value) implements UcastNode {
    }

    record Field(String field, String operator, Object value) implements UcastNode {
    }
}

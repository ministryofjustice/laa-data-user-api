package uk.gov.justice.laa.datauserapi.application.query.mapper;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import uk.gov.justice.laa.datauserapi.exception.OpaUnavailableException;
import uk.gov.justice.laa.datauserapi.security.opa.usersearch.UcastNode;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Translates a UCAST node (as returned by an OPA Compile API filter rule) into a JPA
 * {@link Predicate}, given a caller-supplied map of the only fields the rule is allowed to
 * reference. This is deliberately not a general-purpose, arbitrary-field translator: any field
 * named in the UCAST node that is absent from {@code fields} fails closed with an exception,
 * rather than being ignored or passed through to the database.
 */
public final class UcastPredicateTranslator {

    private UcastPredicateTranslator() {
    }

    /**
     * Binds a UCAST field name to the JPA {@link Expression} it compares against, plus the
     * conversion needed from the raw JSON scalar OPA returned (string/boolean/number) to the
     * Java type that expression actually holds (e.g. an enum or a {@link java.util.UUID}).
     */
    public record FieldBinding(Expression<?> expression, Function<Object, Object> valueMapper) {

        public FieldBinding(Expression<?> expression) {
            this(expression, Function.identity());
        }
    }

    public static Predicate toPredicate(UcastNode node, CriteriaBuilder builder, Map<String, FieldBinding> fields) {
        return switch (node) {
            case UcastNode.Compound compound -> toCompoundPredicate(compound, builder, fields);
            case UcastNode.Field field -> toFieldPredicate(field, builder, fields);
        };
    }

    private static Predicate toCompoundPredicate(UcastNode.Compound compound, CriteriaBuilder builder,
            Map<String, FieldBinding> fields) {
        List<Predicate> children = compound.value().stream()
                .map(child -> toPredicate(child, builder, fields))
                .toList();
        return switch (compound.operator()) {
            case "and" -> builder.and(children.toArray(Predicate[]::new));
            case "or" -> builder.or(children.toArray(Predicate[]::new));
            case "not" -> builder.not(requireSingle(children, compound.operator()));
            default -> throw new OpaUnavailableException(
                    "OPA user search filter response contained an unsupported compound operator");
        };
    }

    private static Predicate requireSingle(List<Predicate> children, String operator) {
        if (children.size() != 1) {
            throw new OpaUnavailableException("OPA user search filter response contained an invalid '" + operator + "' node");
        }
        return children.get(0);
    }

    @SuppressWarnings("unchecked")
    private static Predicate toFieldPredicate(UcastNode.Field field, CriteriaBuilder builder,
            Map<String, FieldBinding> fields) {
        FieldBinding binding = fields.get(field.field());
        if (binding == null) {
            throw new OpaUnavailableException("OPA user search filter response referenced an unsupported field: " + field.field());
        }
        Expression<Object> expression = (Expression<Object>) binding.expression();
        Object value = mapValue(binding, field.value());
        return switch (field.operator()) {
            case "eq" -> builder.equal(expression, value);
            case "ne" -> builder.notEqual(expression, value);
            case "in" -> expression.in((Collection<?>) value);
            case "nin" -> builder.not(expression.in((Collection<?>) value));
            case "lt" -> builder.lessThan(asComparable(expression), (Comparable<Object>) value);
            case "lte" -> builder.lessThanOrEqualTo(asComparable(expression), (Comparable<Object>) value);
            case "gt" -> builder.greaterThan(asComparable(expression), (Comparable<Object>) value);
            case "gte" -> builder.greaterThanOrEqualTo(asComparable(expression), (Comparable<Object>) value);
            case "contains" -> builder.like(asString(expression), "%" + escapeLike((String) value) + "%", '\\');
            case "startswith" -> builder.like(asString(expression), escapeLike((String) value) + "%", '\\');
            case "endswith" -> builder.like(asString(expression), "%" + escapeLike((String) value), '\\');
            default -> throw new OpaUnavailableException(
                    "OPA user search filter response contained an unsupported field operator: " + field.operator());
        };
    }

    private static Object mapValue(FieldBinding binding, Object raw) {
        if (raw instanceof Collection<?> values) {
            return values.stream().map(binding.valueMapper()).toList();
        }
        return binding.valueMapper().apply(raw);
    }

    @SuppressWarnings("unchecked")
    private static Expression<Comparable<Object>> asComparable(Expression<Object> expression) {
        return (Expression<Comparable<Object>>) (Expression<?>) expression;
    }

    @SuppressWarnings("unchecked")
    private static Expression<String> asString(Expression<Object> expression) {
        return (Expression<String>) (Expression<?>) expression;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}

package com.svedentsov.qa.agentops.application.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Component
public class MetricFormulaEvaluator {

    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL64;
    private static final int RESULT_SCALE = 6;

    public BigDecimal evaluate(String expression, Map<String, BigDecimal> variables) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        List<String> postfix = toPostfix(tokenize(expression));
        ArrayDeque<BigDecimal> stack = new ArrayDeque<>();
        for (String token : postfix) {
            if (isOperator(token)) {
                if (stack.size() < 2) {
                    return null;
                }
                BigDecimal right = stack.pop();
                BigDecimal left = stack.pop();
                BigDecimal value = apply(left, right, token);
                if (value == null) {
                    return null;
                }
                stack.push(value);
            } else {
                BigDecimal value = parseValue(token, variables);
                if (value == null) {
                    return null;
                }
                stack.push(value);
            }
        }
        return stack.size() == 1 ? stack.pop() : null;
    }

    public FormulaEvaluationResult evaluateConfigured(
            String expression,
            Map<String, Object> config,
            Map<String, BigDecimal> variables
    ) {
        String operator = stringValue(config == null ? null : config.get("operator"));
        if (operator == null || operator.isBlank()) {
            BigDecimal value = evaluate(expression, variables);
            return value == null
                    ? FormulaEvaluationResult.missing("Formula variables are missing or expression is unsupported")
                    : FormulaEvaluationResult.calculated(value);
        }

        return switch (operator.trim().toLowerCase(Locale.ROOT)) {
            case "divide" -> evaluateDivide(config, variables);
            case "ratio", "rate" -> evaluateRatio(config, variables, false);
            case "percentage", "percent" -> evaluateRatio(config, variables, true);
            case "ratio_per_1000" -> evaluateRatioPer(config, variables, new BigDecimal("1000"));
            case "sum" -> evaluateSum(config, variables);
            case "cost" -> evaluateCost(config, variables);
            case "percentile", "p95", "p99", "p50" -> evaluatePassthrough(config, variables);
            case "stddev", "standard_deviation" -> evaluatePassthrough(config, variables);
            case "average", "avg" -> evaluatePassthrough(config, variables);
            default -> {
                BigDecimal value = evaluate(expression, variables);
                yield value == null
                        ? FormulaEvaluationResult.missing("Unsupported formula operator: " + operator)
                        : FormulaEvaluationResult.calculated(value);
            }
        };
    }

    private FormulaEvaluationResult evaluateDivide(Map<String, Object> config, Map<String, BigDecimal> variables) {
        BigDecimal numerator = valueFromConfig(config, variables, "numerator", "input");
        BigDecimal denominator = valueFromConfig(config, variables, "denominator");
        if (denominator == null) {
            denominator = numberValue(config.get("by"));
        }
        return divide(numerator, denominator);
    }

    private FormulaEvaluationResult evaluateRatio(
            Map<String, Object> config,
            Map<String, BigDecimal> variables,
            boolean percentage
    ) {
        BigDecimal numerator = valueFromConfig(config, variables, "numerator", "input");
        BigDecimal denominator = valueFromConfig(config, variables, "denominator", "total", "count");
        FormulaEvaluationResult result = divide(numerator, denominator);
        if (!result.hasValue() || !percentage) {
            return result;
        }
        return FormulaEvaluationResult.calculated(result.value().multiply(new BigDecimal("100")).setScale(RESULT_SCALE, RoundingMode.HALF_UP));
    }

    private FormulaEvaluationResult evaluateRatioPer(
            Map<String, Object> config,
            Map<String, BigDecimal> variables,
            BigDecimal multiplier
    ) {
        BigDecimal numerator = valueFromConfig(config, variables, "numerator", "input");
        BigDecimal denominator = valueFromConfig(config, variables, "denominator", "total");
        FormulaEvaluationResult result = divide(numerator, denominator);
        if (!result.hasValue()) {
            return result;
        }
        return FormulaEvaluationResult.calculated(result.value().multiply(multiplier).setScale(RESULT_SCALE, RoundingMode.HALF_UP));
    }

    private FormulaEvaluationResult evaluateSum(Map<String, Object> config, Map<String, BigDecimal> variables) {
        List<String> inputs = stringList(config.get("inputs"));
        if (inputs.isEmpty()) {
            return FormulaEvaluationResult.missing("Formula config must contain inputs");
        }
        BigDecimal total = BigDecimal.ZERO;
        for (String input : inputs) {
            BigDecimal value = variables == null ? null : variables.get(input);
            if (value == null) {
                return FormulaEvaluationResult.missing("Missing formula input: " + input);
            }
            total = total.add(value);
        }
        return FormulaEvaluationResult.calculated(total);
    }

    private FormulaEvaluationResult evaluateCost(Map<String, Object> config, Map<String, BigDecimal> variables) {
        BigDecimal promptTokens = valueFromConfig(config, variables, "promptTokens", "prompt_tokens");
        BigDecimal completionTokens = valueFromConfig(config, variables, "completionTokens", "completion_tokens");
        BigDecimal pricing = valueFromConfig(config, variables, "pricing", "modelPricing", "model_pricing");
        if (promptTokens == null || completionTokens == null || pricing == null) {
            return FormulaEvaluationResult.missing("Cost formula requires prompt tokens, completion tokens and model pricing");
        }
        return FormulaEvaluationResult.calculated(promptTokens.add(completionTokens).multiply(pricing).setScale(RESULT_SCALE, RoundingMode.HALF_UP));
    }

    private FormulaEvaluationResult evaluatePassthrough(Map<String, Object> config, Map<String, BigDecimal> variables) {
        BigDecimal value = valueFromConfig(config, variables, "output", "input", "source", "metric", "signal");
        if (value == null) {
            return FormulaEvaluationResult.missing("Formula input is missing");
        }
        return FormulaEvaluationResult.calculated(value);
    }

    private FormulaEvaluationResult divide(BigDecimal numerator, BigDecimal denominator) {
        if (numerator == null || denominator == null) {
            return FormulaEvaluationResult.missing("Formula numerator or denominator is missing");
        }
        if (denominator.compareTo(BigDecimal.ZERO) == 0) {
            return FormulaEvaluationResult.missing("Formula denominator is zero");
        }
        return FormulaEvaluationResult.calculated(numerator.divide(denominator, MATH_CONTEXT).setScale(RESULT_SCALE, RoundingMode.HALF_UP));
    }

    private BigDecimal valueFromConfig(Map<String, Object> config, Map<String, BigDecimal> variables, String... keys) {
        if (config == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object raw = config.get(key);
            BigDecimal literal = numberValue(raw);
            if (literal != null) {
                return literal;
            }
            String variableName = stringValue(raw);
            if (variableName == null || variableName.isBlank()) {
                variableName = key;
            }
            BigDecimal value = variables == null ? null : variables.get(variableName);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private List<String> tokenize(String expression) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < expression.length(); i++) {
            char ch = expression.charAt(i);
            if (Character.isWhitespace(ch)) {
                flush(tokens, current);
                continue;
            }
            if ("+-*/()".indexOf(ch) >= 0) {
                flush(tokens, current);
                tokens.add(String.valueOf(ch));
                continue;
            }
            current.append(ch);
        }
        flush(tokens, current);
        return tokens;
    }

    private void flush(List<String> tokens, StringBuilder current) {
        if (!current.isEmpty()) {
            tokens.add(current.toString());
            current.setLength(0);
        }
    }

    private List<String> toPostfix(List<String> tokens) {
        List<String> output = new ArrayList<>();
        ArrayDeque<String> operators = new ArrayDeque<>();
        for (String token : tokens) {
            if ("(".equals(token)) {
                operators.push(token);
            } else if (")".equals(token)) {
                while (!operators.isEmpty() && !"(".equals(operators.peek())) {
                    output.add(operators.pop());
                }
                if (!operators.isEmpty()) {
                    operators.pop();
                }
            } else if (isOperator(token)) {
                while (!operators.isEmpty() && isOperator(operators.peek()) && precedence(operators.peek()) >= precedence(token)) {
                    output.add(operators.pop());
                }
                operators.push(token);
            } else {
                output.add(token);
            }
        }
        while (!operators.isEmpty()) {
            String operator = operators.pop();
            if (!"(".equals(operator)) {
                output.add(operator);
            }
        }
        return output;
    }

    private boolean isOperator(String token) {
        return "+".equals(token) || "-".equals(token) || "*".equals(token) || "/".equals(token);
    }

    private int precedence(String operator) {
        return "*".equals(operator) || "/".equals(operator) ? 2 : 1;
    }

    private BigDecimal parseValue(String token, Map<String, BigDecimal> variables) {
        BigDecimal variableValue = variables == null ? null : variables.get(token);
        if (variableValue != null) {
            return variableValue;
        }
        try {
            return new BigDecimal(token);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private BigDecimal numberValue(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private BigDecimal apply(BigDecimal left, BigDecimal right, String operator) {
        return switch (operator) {
            case "+" -> left.add(right);
            case "-" -> left.subtract(right);
            case "*" -> left.multiply(right);
            case "/" -> right.compareTo(BigDecimal.ZERO) == 0 ? null : left.divide(right, MATH_CONTEXT);
            default -> null;
        };
    }

    public record FormulaEvaluationResult(
            BigDecimal value,
            String missingReason
    ) {

        public static FormulaEvaluationResult calculated(BigDecimal value) {
            return new FormulaEvaluationResult(value, null);
        }

        public static FormulaEvaluationResult missing(String missingReason) {
            return new FormulaEvaluationResult(null, missingReason);
        }

        public boolean hasValue() {
            return value != null;
        }
    }
}

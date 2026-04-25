package com.svedentsov.qa.agentops.application.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class MetricFormulaEvaluator {

    private static final MathContext MATH_CONTEXT = MathContext.DECIMAL64;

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

    private BigDecimal apply(BigDecimal left, BigDecimal right, String operator) {
        return switch (operator) {
            case "+" -> left.add(right);
            case "-" -> left.subtract(right);
            case "*" -> left.multiply(right);
            case "/" -> right.compareTo(BigDecimal.ZERO) == 0 ? null : left.divide(right, MATH_CONTEXT);
            default -> null;
        };
    }
}

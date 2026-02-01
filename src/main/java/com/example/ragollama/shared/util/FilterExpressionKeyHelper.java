package com.example.ragollama.shared.util;

import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.util.DigestUtils;
import java.nio.charset.StandardCharsets;

public final class FilterExpressionKeyHelper {

    private FilterExpressionKeyHelper() {
    }

    public static String generateKey(Filter.Expression expression) {
        if (expression == null) {
            return "null_filter";
        }
        String stringRepresentation = expressionToString(expression);
        return DigestUtils.md5DigestAsHex(stringRepresentation.getBytes(StandardCharsets.UTF_8));
    }

    private static String expressionToString(Filter.Expression expr) {
        StringBuilder sb = new StringBuilder();
        sb.append(expr.type()).append("(");
        if (expr.left() instanceof Filter.Key key) {
            sb.append(key.key());
        } else if (expr.left() instanceof Filter.Expression leftExpr) {
            sb.append(expressionToString(leftExpr));
        }

        sb.append(",");

        if (expr.right() instanceof Filter.Value val) {
            sb.append(val.value());
        } else if (expr.right() instanceof Filter.Expression rightExpr) {
            sb.append(expressionToString(rightExpr));
        }
        sb.append(")");
        return sb.toString();
    }
}

package com.thinkxecai.datatool.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolParameter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * "No pack tool accepts SQL or reads audit data" (spec data-tool-packs): no argument can carry query text, and every
 * statement the tools run is a constant that reads only the schema {@code payment_platform}.
 */
class PaymentPlatformStatementsTest {

    /** The only free-text arguments, each used as a bound value. */
    private static final Set<String> TEXT_ARGUMENTS = Set.of("accountId", "paymentId", "refundId", "subscriptionId",
            "invoiceId", "customerId", "endpointId", "eventId", "deliveryId", "requestId", "incidentId", "email",
            "service", "region", "route", "errorCode");

    private static final List<Class<?>> TOOL_CLASSES =
            List.of(AccountTools.class, PaymentTools.class, WebhookTools.class, RuntimeTools.class);

    /**
     * A table read by FROM or JOIN (not a bound value such as :from) that is neither in the schema nor a subquery, a
     * lateral join or a JSON function.
     */
    private static final Pattern OTHER_TABLE = Pattern.compile(
            "(?<![:\\w])(?:FROM|JOIN)\\s+(?!payment_platform\\.|\\(|LATERAL\\b|jsonb_array_elements\\()(\\S+)",
            Pattern.CASE_INSENSITIVE);

    private final List<DataTool> tools = new PaymentPlatformPack(null, new RetentionPeriods("")).tools();

    @Test
    void noArgumentIsFreeTextButIdsAndLookupValues() {
        for (DataTool tool : tools) {
            for (DataToolParameter parameter : tool.parameters()) {
                if (parameter.type() == DataToolParameter.Type.TEXT || parameter.type() == DataToolParameter.Type.ID) {
                    assertThat(TEXT_ARGUMENTS).as(tool.name() + " " + parameter.name()).contains(parameter.name());
                }
                assertThat(parameter.name().toLowerCase())
                        .as(tool.name() + " " + parameter.name())
                        .doesNotContain("sql", "query", "table", "column", "sort", "order", "where", "filter");
            }
        }
    }

    @Test
    void everyStatementReadsOnlyThePaymentPlatformSchema() throws IllegalAccessException {
        List<String> statements = statements();
        assertThat(statements).hasSizeGreaterThanOrEqualTo(20);
        for (String sql : statements) {
            Matcher other = OTHER_TABLE.matcher(sql);
            assertThat(other.find()).as("a table outside payment_platform in: " + sql).isFalse();
            assertThat(sql.toLowerCase()).doesNotContain("audit").doesNotContain("insert ").doesNotContain("update ")
                    .doesNotContain("delete ").doesNotContain(";");
        }
    }

    /** Every constant statement of the tool classes: their static final strings that select. */
    private static List<String> statements() throws IllegalAccessException {
        List<String> statements = new ArrayList<>();
        for (Class<?> type : TOOL_CLASSES) {
            for (Field field : type.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers) && field.getType() == String.class) {
                    field.setAccessible(true);
                    String value = (String) field.get(null);
                    if (value.contains("SELECT")) {
                        statements.add(value);
                    }
                }
            }
        }
        return statements;
    }

}

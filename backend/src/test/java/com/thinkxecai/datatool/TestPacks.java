package com.thinkxecai.datatool;

import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RetrievalPlan;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A pack and a mode that exist only in tests (roadmap step 8): nothing in main code names them, so a test that
 * imports them proves that a new pack, and a mode that offers packs, need no runtime change.
 */
@TestConfiguration
public class TestPacks {

    public static final String PACK = "test_pack";
    public static final String TOOL = "echo_record";
    public static final String MODE = "TEST_PACKS";

    @Bean
    DataToolPack testPack() {
        return pack(PACK, new EchoRecord());
    }

    @Bean
    RagMode testPacksMode() {
        return new PacksMode();
    }

    /** A pack of {@code tools} named {@code name}, described. */
    public static DataToolPack pack(String name, DataTool... tools) {
        return new DataToolPack() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public String label() {
                return name + " label";
            }

            @Override
            public String description() {
                return name + " description";
            }

            @Override
            public List<DataTool> tools() {
                return List.of(tools);
            }
        };
    }

    /** {@code pack} declaring these condition fields. */
    public static DataToolPack withFields(DataToolPack pack, ConditionField... fields) {
        return new DataToolPack() {
            @Override
            public String name() {
                return pack.name();
            }

            @Override
            public String label() {
                return pack.label();
            }

            @Override
            public String description() {
                return pack.description();
            }

            @Override
            public List<DataTool> tools() {
                return pack.tools();
            }

            @Override
            public List<ConditionField> conditionFields() {
                return List.of(fields);
            }
        };
    }

    /**
     * Returns {@code count} records (1 by default) for {@code recordId}, each with the time it was asked at, fetched
     * as a pack fetches: at most the cap and one more.
     */
    public static class EchoRecord implements DataTool {

        private final String name;

        public EchoRecord() {
            this(TOOL);
        }

        public EchoRecord(String name) {
            this.name = name;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String group() {
            return "query_tests";
        }

        @Override
        public String description() {
            return "Echoes a test record.";
        }

        @Override
        public List<DataToolParameter> parameters() {
            return List.of(
                    DataToolParameter.required("recordId", DataToolParameter.Type.ID, "The record."),
                    DataToolParameter.requiredEnum("environment", List.of("sandbox", "production"), "The environment."),
                    DataToolParameter.optional("count", DataToolParameter.Type.INTEGER, "How many records."),
                    DataToolParameter.optional("since", DataToolParameter.Type.TIME, "A time."),
                    DataToolParameter.optional("failedOnly", DataToolParameter.Type.BOOLEAN, "A flag."));
        }

        @Override
        public DataToolResult run(DataToolArguments arguments, DataToolCall call) {
            int count = arguments.has("count") ? arguments.number("count") : 1;
            List<Map<String, Object>> fetched = new ArrayList<>();
            for (int i = 1; i <= Math.min(count, DataToolResult.ROW_CAP + 1); i++) {
                Map<String, Object> record = new LinkedHashMap<>();
                record.put(DataToolResult.EVIDENCE_ID, "sql:test:" + arguments.text("recordId") + (i == 1 ? "" : "-" + i));
                record.put("at", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(call.time()));
                fetched.add(record);
            }
            return count == 0 ? DataToolResult.of(List.of()) : DataToolResult.capped(fetched);
        }
    }

    /** A mode with no fixed retrieval that offers the agent's packs. */
    static final class PacksMode implements RagMode {

        @Override
        public String name() {
            return MODE;
        }

        @Override
        public String label() {
            return "Test packs";
        }

        @Override
        public String description() {
            return "Offers the agent's data tool packs.";
        }

        @Override
        public int order() {
            return 95;
        }

        @Override
        public Set<String> strategies() {
            return Set.of();
        }

        @Override
        public Optional<RetrievalPlan> plan(RagContext context) {
            return Optional.empty();
        }

        @Override
        public List<ToolCallback> retrievalTools(RagContext context) {
            return List.of();
        }

        @Override
        public String guidance(RagContext context) {
            return "";
        }

        @Override
        public boolean offersDataToolPacks() {
            return true;
        }
    }

}

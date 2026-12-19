import type { ToolPack } from '../api/api'

const GROUPS = ['query_accounts', 'query_payments', 'query_webhooks', 'get_runtime_state']

/**
 * `GET /tool-packs` shaped as the backend answers it: one pack of 20 tools in four groups, in group order. The
 * tool names are the tests' own; only the count and the grouping matter here.
 */
export const TOOL_PACKS: ToolPack[] = [
  {
    name: 'payment_platform',
    label: 'Payment platform',
    description: 'Read-only lookups of accounts, payments, webhooks and runtime logs.',
    tools: GROUPS.flatMap((group, g) =>
      Array.from({ length: 5 }, (_, i) => ({
        name: `${group}_tool_${g * 5 + i + 1}`,
        group,
        description: `Tool ${g * 5 + i + 1}.`,
      })),
    ),
  },
]

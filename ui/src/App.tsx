import { CheckOutlined } from '@ant-design/icons'
import { ConfigProvider } from 'antd'
import { type ReactNode, Suspense, lazy } from 'react'
import { BrowserRouter, Route, Routes, useLocation } from 'react-router'
import AgentTabContent from './components/tabs/AgentTabContent'
import ChatTabContent from './components/tabs/ChatTabContent'
import EvaluationTabContent from './components/tabs/EvaluationTabContent'
import KnowledgeBaseTabContent from './components/tabs/KnowledgeBaseTabContent'
import AgentsProvider from './contexts/AgentsProvider'
import ChatSessionsProvider from './contexts/ChatSessionsProvider'
import EvalDatasetsProvider from './contexts/EvalDatasetsProvider'
import KnowledgeBasesProvider from './contexts/KnowledgeBasesProvider'
import RagModesProvider from './contexts/RagModesProvider'
import ToolsProvider from './contexts/ToolsProvider'
import { usePageCount } from './hooks/usePageCount'
import Content from './layout/Content'
import { COLUMN } from './layout/column'
import Layout from './layout/Layout'
import Sidebar from './layout/Sidebar'
import SkipLink from './layout/SkipLink'
import { isListRoute, sectionOf } from './layout/sections'
import { buttonConfig, theme } from './theme'
import { cx } from './utils/cx'

// Each page is its own chunk, loaded when first opened: the chat brings a Markdown parser and
// sanitizer, the agent pages their dialogs (Phase 13 follow-up, the bundle was over Vite's 500 kB).
const AgentChatView = lazy(() => import('./components/views/AgentChatView'))
const AgentHomeView = lazy(() => import('./components/views/AgentHomeView'))
const AgentProfileView = lazy(() => import('./components/views/AgentProfileView'))
const EvalComparisonView = lazy(() => import('./components/views/EvalComparisonView'))
const EvalDatasetView = lazy(() => import('./components/views/EvalDatasetView'))
const EvalRunView = lazy(() => import('./components/views/EvalRunView'))
const EvalScoringView = lazy(() => import('./components/views/EvalScoringView'))
const EvaluationHomeView = lazy(() => import('./components/views/EvaluationHomeView'))
const KnowledgeBaseView = lazy(() => import('./components/views/KnowledgeBaseView'))
const NotFoundView = lazy(() => import('./components/views/NotFoundView'))
const OverviewView = lazy(() => import('./components/views/OverviewView'))

const TABS = {
  agents: <AgentTabContent />,
  chats: <ChatTabContent />,
  knowledgeBases: <KnowledgeBaseTabContent />,
  evaluation: <EvaluationTabContent />,
}

/** The layout and the routes from tech-stack.md → Frontend Architecture; rendered inside a router. */
export function AppRoutes() {
  const { pathname } = useLocation()
  const section = sectionOf(pathname)
  // A narrow screen shows the list on a section's own route and the page everywhere else (ADR 063).
  const listScreen = section !== null && isListRoute(pathname)
  const page = usePageCount()
  return (
    <EvalDatasetsProvider active={section === 'evaluation'}>
      <Layout>
        <SkipLink />
        <Sidebar active={section} hiddenWhenNarrow={!listScreen}>
          {section === 'overview' ? undefined : section && TABS[section]}
        </Sidebar>
        <Content page={page} hiddenWhenNarrow={listScreen}>
          <Suspense fallback={<p className={cx(COLUMN, 'm-0 py-9 text-muted')}>Loading…</p>}>
            <div
              key={page}
              className="flex min-w-0 flex-1 flex-col"
              data-entering={page > 0 || undefined}
            >
              <Routes>
                <Route path="/" element={<OverviewView />} />
                <Route path="/agent" element={<AgentHomeView />} />
                <Route path="/agent/:agentId" element={<AgentProfileView />} />
                <Route path="/chat" element={<AgentChatView />} />
                <Route path="/chat/new" element={<AgentChatView />} />
                <Route path="/chat/:chatSessionId" element={<AgentChatView />} />
                <Route path="/knowledge-base" element={<KnowledgeBaseView />} />
                <Route path="/knowledge-base/:knowledgeBaseId" element={<KnowledgeBaseView />} />
                <Route path="/evaluation" element={<EvaluationHomeView />} />
                <Route path="/evaluation/compare" element={<EvalComparisonView />} />
                <Route path="/evaluation/:datasetId" element={<EvalDatasetView />} />
                <Route path="/evaluation/run/:runId" element={<EvalRunView />} />
                <Route path="/evaluation/scoring/:scoringId" element={<EvalScoringView />} />
                <Route path="*" element={<NotFoundView />} />
              </Routes>
            </div>
          </Suspense>
        </Content>
      </Layout>
    </EvalDatasetsProvider>
  )
}

/** The shared lists every screen reads. */
export function AppProviders({ children }: { children: ReactNode }) {
  return (
    <ConfigProvider
      theme={theme}
      button={buttonConfig}
      select={{ menuItemSelectedIcon: <CheckOutlined /> }}
    >
      <ToolsProvider>
        <RagModesProvider>
          <KnowledgeBasesProvider>
            <AgentsProvider>
              <ChatSessionsProvider>{children}</ChatSessionsProvider>
            </AgentsProvider>
          </KnowledgeBasesProvider>
        </RagModesProvider>
      </ToolsProvider>
    </ConfigProvider>
  )
}

export default function App() {
  return (
    <AppProviders>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </AppProviders>
  )
}

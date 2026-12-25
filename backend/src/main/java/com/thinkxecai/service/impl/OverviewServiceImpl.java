package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.thinkxecai.mapper.OverviewMapper;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.OverviewAgentEntity;
import com.thinkxecai.model.entity.OverviewKbEntity;
import com.thinkxecai.model.entity.OverviewRunEntity;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.OverviewVO;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.service.EvalScoringFacadeService;
import com.thinkxecai.service.OverviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class OverviewServiceImpl implements OverviewService {

    /** How many chats the overview lists (ADR 105). */
    static final int RECENT_CHATS = 5;

    private final OverviewMapper mapper;
    private final RagModeRegistry ragModes;
    private final EvalScoringFacadeService scorings;

    @Override
    // One snapshot for every query, so the counts agree with the lists and a scoring cannot vanish mid-read.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OverviewVO read() {
        return new OverviewVO(agents(), chats(), knowledgeBases(), evaluation());
    }

    private OverviewVO.AgentsVO agents() {
        List<OverviewAgentEntity> agents = mapper.listAgents();
        Map<String, Integer> byMode = new LinkedHashMap<>();
        ragModes.names().forEach(mode -> byMode.put(mode, 0));
        agents.forEach(agent -> byMode.merge(agent.getRagMode(), 1, Integer::sum));
        List<OverviewVO.AgentItemVO> items = agents.stream()
                .map(agent -> new OverviewVO.AgentItemVO(agent.getId().toString(), agent.getName(),
                        agent.getRagMode()))
                .toList();
        return new OverviewVO.AgentsVO(agents.size(), byMode, items);
    }

    private OverviewVO.ChatsVO chats() {
        List<OverviewVO.ChatItemVO> recent = mapper.listRecentChats(RECENT_CHATS).stream()
                .map(chat -> new OverviewVO.ChatItemVO(chat.getId().toString(), chat.getTitle(),
                        chat.getAgentId() == null ? null : chat.getAgentId().toString(), chat.getAgentName(),
                        chat.getUpdatedAt()))
                .toList();
        return new OverviewVO.ChatsVO(mapper.countChats(), recent);
    }

    private OverviewVO.KnowledgeBasesVO knowledgeBases() {
        List<OverviewKbEntity> kbs = mapper.listKnowledgeBases();
        List<OverviewVO.KnowledgeBaseItemVO> items = kbs.stream()
                .map(kb -> new OverviewVO.KnowledgeBaseItemVO(kb.getId().toString(), kb.getName(), kb.getDocuments(),
                        kb.getSections()))
                .toList();
        int documents = kbs.stream().mapToInt(OverviewKbEntity::getDocuments).sum();
        return new OverviewVO.KnowledgeBasesVO(kbs.size(), documents, items);
    }

    private OverviewVO.EvaluationVO evaluation() {
        return new OverviewVO.EvaluationVO(mapper.countDatasets(), latestRun(mapper.selectLatestRun()),
                latestScoring(mapper.selectLatestScoring()));
    }

    private static OverviewVO.LatestRunVO latestRun(OverviewRunEntity run) {
        if (run == null) {
            return null;
        }
        EvalRunAgentVO agent = run.getAgent() == null ? null
                : StoredJson.read(run.getAgent(), new TypeReference<EvalRunAgentVO>() { });
        return new OverviewVO.LatestRunVO(run.getId().toString(), run.getDatasetId().toString(), run.getDatasetName(),
                EvalRunVO.Kind.valueOf(run.getKind()), agent == null ? null : agent.name(),
                agent == null ? null : agent.ragMode(), EvalRunVO.Status.valueOf(run.getStatus()),
                run.getCasesDone(), run.getCasesTotal(), run.getStartedAt());
    }

    private OverviewVO.LatestScoringVO latestScoring(EvalScoringEntity scoring) {
        if (scoring == null) {
            return null;
        }
        EvalScoringVO.Status status = EvalScoringVO.Status.valueOf(scoring.getStatus());
        // A scoring has a report only once it has completed (ADR 099); until then its figures are null.
        EvalScoringReportVO.FiguresVO overall = status == EvalScoringVO.Status.COMPLETED
                ? scorings.getReport(scoring.getId()).overall() : null;
        return new OverviewVO.LatestScoringVO(scoring.getId().toString(), scoring.getRunId().toString(), status,
                scoring.getCasesDone(), scoring.getCasesTotal(), scoring.getStartedAt(),
                overall == null ? null : overall.passRate(), overall == null ? null : overall.faithfulness(),
                overall == null ? null : overall.relevancy());
    }

}

package com.thinkxecai.mapper;

import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.OverviewAgentEntity;
import com.thinkxecai.model.entity.OverviewChatEntity;
import com.thinkxecai.model.entity.OverviewKbEntity;
import com.thinkxecai.model.entity.OverviewRunEntity;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** The overview's reads (ADR 105); SQL lives in resources/mapper/OverviewMapper.xml. */
public interface OverviewMapper {

    /** Every agent, newest first. */
    List<OverviewAgentEntity> listAgents();

    /** The number of chats; an evaluation run's sessions are not chats. */
    int countChats();

    /** The {@code limit} chats changed last, newest first, with their agent's name. */
    List<OverviewChatEntity> listRecentChats(@Param("limit") int limit);

    /** Every knowledge base with its documents and sections, by name. */
    List<OverviewKbEntity> listKnowledgeBases();

    int countDatasets();

    /** The run of any dataset started last, or null. */
    OverviewRunEntity selectLatestRun();

    /** The scoring started last, or null. */
    EvalScoringEntity selectLatestScoring();

}

package com.thinkxecai.service;

import com.thinkxecai.model.vo.RetrievalLogVO;

import java.util.List;
import java.util.UUID;

/** The retrieval log as the API lists it (ADR 074); rows are written only by the agent runtime. */
public interface RetrievalLogFacadeService {

    /** Oldest first; empty for a session without rows. Unknown session → BizException 404. */
    List<RetrievalLogVO> listRetrievalLogBySession(UUID sessionId);

}

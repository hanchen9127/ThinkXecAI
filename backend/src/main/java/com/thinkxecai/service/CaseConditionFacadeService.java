package com.thinkxecai.service;

import com.thinkxecai.model.vo.CaseConditionEntryVO;

import java.util.List;
import java.util.UUID;

public interface CaseConditionFacadeService {

    /** A session's extractions in message order; an unknown session is a 404, as for the retrieval log. */
    List<CaseConditionEntryVO> listCaseConditionsBySession(UUID sessionId);

}

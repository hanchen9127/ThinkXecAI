package com.thinkxecai.service;

import com.thinkxecai.model.vo.RagModeVO;

import java.util.List;

public interface RagModeFacadeService {

    /** Every registered RAG mode, by order then name, the default for new agents marked (ADR 071). */
    List<RagModeVO> listRagModes();

}

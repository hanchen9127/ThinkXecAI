package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.CaseConditionEntryVO;
import com.thinkxecai.service.CaseConditionFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/case-conditions")
@RequiredArgsConstructor
public class CaseConditionController {

    private final CaseConditionFacadeService caseConditionFacadeService;

    /** A session's case-condition extractions in message order, each with the conditions after it (ADR 096). */
    @GetMapping("/session/{sessionId}")
    public ApiResponse<List<CaseConditionEntryVO>> listCaseConditionsBySession(@PathVariable UUID sessionId) {
        return ApiResponse.success(caseConditionFacadeService.listCaseConditionsBySession(sessionId));
    }

}

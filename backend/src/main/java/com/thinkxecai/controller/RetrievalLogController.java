package com.thinkxecai.controller;

import com.thinkxecai.common.ApiResponse;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.service.RetrievalLogFacadeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/retrieval-log")
@RequiredArgsConstructor
public class RetrievalLogController {

    private final RetrievalLogFacadeService retrievalLogFacadeService;

    /** A session's retrievals, oldest first, each with the sections as the model saw them (ADR 074). */
    @GetMapping("/session/{sessionId}")
    public ApiResponse<List<RetrievalLogVO>> listRetrievalLogBySession(@PathVariable UUID sessionId) {
        return ApiResponse.success(retrievalLogFacadeService.listRetrievalLogBySession(sessionId));
    }

}

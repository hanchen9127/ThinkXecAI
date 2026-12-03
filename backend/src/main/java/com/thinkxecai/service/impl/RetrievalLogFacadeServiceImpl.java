package com.thinkxecai.service.impl;

import com.thinkxecai.converter.RetrievalLogConverter;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.model.vo.RetrievalLogVO;
import com.thinkxecai.service.RetrievalLogFacadeService;
import com.thinkxecai.service.RetrievalLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RetrievalLogFacadeServiceImpl implements RetrievalLogFacadeService {

    private final ChatSessionMapper chatSessionMapper;
    private final RetrievalLogService retrievalLogService;
    private final RetrievalLogConverter retrievalLogConverter;

    @Override
    @Transactional(readOnly = true)
    public List<RetrievalLogVO> listRetrievalLogBySession(UUID sessionId) {
        if (chatSessionMapper.selectById(sessionId) == null) {
            throw new BizException(404, "Chat session not found");
        }
        return retrievalLogService.listBySession(sessionId).stream().map(retrievalLogConverter::toVO).toList();
    }

}

package com.thinkxecai.service.impl;

import com.thinkxecai.conditions.CaseConditions;
import com.thinkxecai.conditions.ConditionChange;
import com.thinkxecai.conditions.ConditionEntry;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.model.vo.CaseConditionEntryVO;
import com.thinkxecai.model.vo.ConditionChangeVO;
import com.thinkxecai.model.vo.ConditionValueVO;
import com.thinkxecai.service.CaseConditionFacadeService;
import com.thinkxecai.service.CaseConditionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CaseConditionFacadeServiceImpl implements CaseConditionFacadeService {

    private final ChatSessionMapper chatSessionMapper;
    private final CaseConditionService caseConditionService;

    @Override
    @Transactional(readOnly = true)
    public List<CaseConditionEntryVO> listCaseConditionsBySession(UUID sessionId) {
        if (chatSessionMapper.selectById(sessionId) == null) {
            throw new BizException(404, "Chat session not found");
        }
        return caseConditionService.listBySession(sessionId).stream().map(CaseConditionFacadeServiceImpl::toVO).toList();
    }

    private static CaseConditionEntryVO toVO(ConditionEntry entry) {
        return CaseConditionEntryVO.builder()
                .messageId(entry.messageId().toString())
                .failed(entry.failed())
                .changes(entry.changes().stream().map(CaseConditionFacadeServiceImpl::toVO).toList())
                .conditions(values(entry.after()))
                .build();
    }

    private static ConditionChangeVO toVO(ConditionChange change) {
        return ConditionChangeVO.builder()
                .field(change.field())
                .kind(change.kind())
                .value(change.value())
                .action(change.action())
                .replaces(change.replaces())
                .build();
    }

    private static List<ConditionValueVO> values(CaseConditions conditions) {
        List<ConditionValueVO> values = new ArrayList<>();
        conditions.values().forEach((field, value) -> values.add(new ConditionValueVO(field, List.of(value))));
        conditions.ids().forEach((field, ids) -> values.add(new ConditionValueVO(field, List.copyOf(ids))));
        return values;
    }

}

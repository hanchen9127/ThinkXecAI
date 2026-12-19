package com.thinkxecai.service.impl;

import com.thinkxecai.conditions.CaseConditions;
import com.thinkxecai.conditions.ConditionChange;
import com.thinkxecai.conditions.ConditionEntry;
import com.thinkxecai.conditions.ConditionFields;
import com.thinkxecai.conditions.ConditionReading;
import com.thinkxecai.datatool.ConditionField;
import com.thinkxecai.exception.ChatSessionGoneException;
import com.thinkxecai.mapper.CaseConditionMapper;
import com.thinkxecai.mapper.ChatMessageMapper;
import com.thinkxecai.mapper.ChatSessionMapper;
import com.thinkxecai.model.entity.ConditionExtractionEntity;
import com.thinkxecai.model.entity.SessionConditionEntity;
import com.thinkxecai.service.CaseConditionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CaseConditionServiceImpl implements CaseConditionService {

    static final String OK = "OK";
    static final String FAILED = "FAILED";

    private final CaseConditionMapper caseConditionMapper;
    private final ChatSessionMapper chatSessionMapper;
    private final ChatMessageMapper chatMessageMapper;

    @Override
    @Transactional
    public ConditionReading record(UUID sessionId, UUID messageId, ConditionFields fields,
                                   Optional<ConditionFields.Extracted> extracted) {
        // The lock of a saved message (ADR 037): the session cannot be deleted while the extraction is written.
        if (chatSessionMapper.selectByIdForNoKeyUpdate(sessionId) == null) {
            throw new ChatSessionGoneException(sessionId);
        }
        // A message deleted while it was read gives nothing: its reading would be deleted with it (ADR 096).
        if (chatMessageMapper.lockById(messageId) == null) {
            return new ConditionReading(current(sessionId), List.of(), false);
        }
        if (caseConditionMapper.selectExtractionByMessageId(messageId) != null) {
            return listBySession(sessionId).stream()
                    .filter(entry -> entry.messageId().equals(messageId))
                    .findFirst()
                    .map(entry -> new ConditionReading(entry.after(), entry.changes(), entry.failed()))
                    .orElseThrow();
        }
        CaseConditions before = current(sessionId);
        ConditionExtractionEntity extraction = ConditionExtractionEntity.builder()
                .sessionId(sessionId)
                .messageId(messageId)
                .status(extracted.isPresent() ? OK : FAILED)
                .build();
        caseConditionMapper.insertExtraction(extraction);
        if (extracted.isEmpty()) {
            return ConditionReading.failed(before);
        }
        CaseConditions.Merge merge = before.merge(extracted.get(), fields);
        List<ConditionChange> changes = merge.changes();
        for (int position = 0; position < changes.size(); position++) {
            ConditionChange change = changes.get(position);
            caseConditionMapper.insertCondition(SessionConditionEntity.builder()
                    .extractionId(extraction.getId())
                    .position(position)
                    .field(change.field())
                    .kind(change.kind().name())
                    .value(change.value())
                    .action(change.action().name())
                    .replaces(change.replaces())
                    .build());
        }
        return ConditionReading.of(merge);
    }

    @Override
    @Transactional(readOnly = true)
    public CaseConditions current(UUID sessionId) {
        return CaseConditions.replay(caseConditionMapper.listConditionsBySession(sessionId).stream()
                .map(CaseConditionServiceImpl::toChange)
                .toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ConditionEntry> listBySession(UUID sessionId) {
        Map<UUID, List<ConditionChange>> byExtraction = new LinkedHashMap<>();
        for (SessionConditionEntity row : caseConditionMapper.listConditionsBySession(sessionId)) {
            byExtraction.computeIfAbsent(row.getExtractionId(), id -> new ArrayList<>()).add(toChange(row));
        }
        List<ConditionEntry> entries = new ArrayList<>();
        CaseConditions conditions = CaseConditions.none();
        for (ConditionExtractionEntity extraction : caseConditionMapper.listExtractionsBySession(sessionId)) {
            List<ConditionChange> changes = byExtraction.getOrDefault(extraction.getId(), List.of());
            conditions = conditions.apply(changes);
            entries.add(new ConditionEntry(extraction.getMessageId(), FAILED.equals(extraction.getStatus()), changes,
                    conditions));
        }
        return entries;
    }

    private static ConditionChange toChange(SessionConditionEntity row) {
        return new ConditionChange(row.getField(), ConditionField.Kind.valueOf(row.getKind()), row.getValue(),
                ConditionChange.Action.valueOf(row.getAction()), row.getReplaces());
    }

}

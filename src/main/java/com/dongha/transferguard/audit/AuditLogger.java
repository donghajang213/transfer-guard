package com.dongha.transferguard.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogger {

    private final AuditLogRepository auditLogs;

    public AuditLogger(AuditLogRepository auditLogs) {
        this.auditLogs = auditLogs;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordRejected(String actor, String detail) {
        auditLogs.save(new AuditLog(actor, "TRANSFER_REJECTED", detail));
    }
}
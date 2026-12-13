package com.global.atm_blockchain.dto;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.ScheduledTransaction;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A schedule as the client sees it. The owning user is deliberately left out. */
public record ScheduleResponse(
        Long id,
        String type,
        String currency,
        BigDecimal amount,
        String targetAddress,
        String cronExpression,
        LocalDateTime nextExecutionTime,
        Boolean active) {

    public static ScheduleResponse from(ScheduledTransaction schedule) {
        return new ScheduleResponse(schedule.getId(), schedule.getType(), schedule.getCurrency(),
                CurrencyCode.format(schedule.getAmount()), schedule.getTargetAddress(), schedule.getCronExpression(),
                schedule.getNextExecutionTime(), schedule.getActive());
    }
}

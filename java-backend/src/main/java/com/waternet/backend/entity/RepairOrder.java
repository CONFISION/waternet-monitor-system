package com.waternet.backend.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@TableName("repair_order")
public class RepairOrder {

    @TableId("order_id")
    private UUID orderId;

    private String deviceId;

    private Short leakLevel;

    private String leakLocation;

    private Short orderStatus;

    private Integer assignUserId;

    private LocalDateTime createTime;

    private LocalDateTime finishTime;

    @TableLogic
    private Boolean isDelete;
}

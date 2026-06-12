package com.waternet.backend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * pipe_geom 为 PostGIS geometry 类型，业务查询时通过自定义 SQL / ST_AsText 处理。
 */
@Data
@TableName("pipe_topology")
public class PipeTopology {

    @TableId(value = "pipe_id", type = IdType.AUTO)
    private Integer pipeId;

    private String pipeNo;

    private Integer pipeDiameter;

    private String pipeMaterial;

    private Integer zoneId;

    private String pipeGeom;

    private String nodeStart;

    private String nodeEnd;
}

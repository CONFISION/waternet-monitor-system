/**
 * 抢修工单查询模块（联调与前端工单页基础接口）。
 *
 * <p>工单由 ZeroMQ {@code AI_ALARM} 消息自动创建；本模块提供只读查询能力，
 * 便于验证 Python 预警 → 工单入库全链路。</p>
 *
 * <pre>
 * order/
 * ├── controller/RepairOrderController.java
 * ├── service/RepairOrderQueryService.java
 * ├── enums/OrderStatus.java
 * └── dto/request|response/
 * </pre>
 */
package com.waternet.backend.order;

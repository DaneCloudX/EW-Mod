package com.ew.ew.overview;

import com.ew.ew.overview.OverviewModel.OverviewSnapshot;

/**
 * 团队 / 个人总览的统一只读数据入口。
 *
 * <p>真实网络数据与 {@code /ew debug overview} 的模拟预览必须经过同一套布局、分页与渲染器。
 * 数据源只负责产出快照，不修改玩家附件、物品、试炼或存档。
 */
public interface OverviewDataSource {

    OverviewSnapshot snapshot();

    boolean isPreview();
}

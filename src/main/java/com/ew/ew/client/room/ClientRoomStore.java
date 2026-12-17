package com.ew.ew.client.room;

import com.ew.ew.net.RoomDevicesPayload;
import com.ew.ew.trial.room.RoomDevices;
import com.ew.ew.trial.room.RoomPlan;

import java.util.List;

/**
 * S26.3 客户端只读房间装置缓存（纯数据，无渲染 / 无游戏逻辑）。
 *
 * <p>后续的 {@code RoomDeviceRenderer} / {@code DeviceInteractionHud} 直接从
 * {@link #devices()} / {@link #find(int)} 读 {@link RoomDevices.DeviceView} 即可。
 *
 * <p>生命周期：收到 {@link RoomDevicesPayload} 覆盖；断线 / 切换维度（{@code EWClientEvents}）
 * 调 {@link #clear()}。缓存永远只保存服务端发来的只读视图，不持有任何状态机。
 */
public final class ClientRoomStore {

    private static volatile RoomPlan.RoomKind roomKind = RoomPlan.RoomKind.LEGACY;
    private static volatile List<RoomDevices.DeviceView> views = List.of();

    private ClientRoomStore() {
    }

    /** 收到 S2C 快照：整表替换（服务端权威、全量同步）。 */
    public static void accept(RoomDevicesPayload payload) {
        if (payload == null) {
            clear();
            return;
        }
        roomKind = payload.roomKind() == null ? RoomPlan.RoomKind.LEGACY : payload.roomKind();
        views = payload.devices() == null ? List.of() : List.copyOf(payload.devices());
    }

    /** 断线 / 切换维度 / 离开房间：整表清空。 */
    public static void clear() {
        roomKind = RoomPlan.RoomKind.LEGACY;
        views = List.of();
    }

    public static RoomPlan.RoomKind roomKind() {
        return roomKind;
    }

    /** 只读快照（不可变）。 */
    public static List<RoomDevices.DeviceView> devices() {
        return views;
    }

    public static boolean active() {
        return !views.isEmpty();
    }

    /** 按 id 查一台装置；不存在返回 null。 */
    public static RoomDevices.DeviceView find(int deviceId) {
        for (RoomDevices.DeviceView view : views) {
            if (view.id() == deviceId) {
                return view;
            }
        }
        return null;
    }
}

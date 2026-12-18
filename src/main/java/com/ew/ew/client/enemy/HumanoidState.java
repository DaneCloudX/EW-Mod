package com.ew.ew.client.enemy;

import com.ew.ew.enemy.BossBrain;
import com.ew.ew.enemy.EnemyProfile.CombatPose;
import com.ew.ew.enemy.EnemyProfile.EnemyKind;
import com.ew.ew.enemy.EnemyLock;
import com.ew.ew.enemy.EnemyVitals;

import net.minecraft.client.renderer.entity.state.HumanoidRenderState;

/**
 * 六只试手小怪的渲染快照。
 *
 * <p>继承当前版本的人形 {@code HumanoidRenderState}；所有字段都是从实体
 * {@code SynchedEntityData} 拷出来的值 / 枚举，**绝不保存实体引用**。
 * 模型只按这份快照摆骨头。
 */
public class HumanoidState extends HumanoidRenderState {

    public EnemyKind kind = EnemyKind.M1_DISGUISED;
    public CombatPose pose = CombatPose.IDLE;

    /** 当前姿态已经持续了多少 tick（含 partial）。 */
    public float poseAge;
    /** 该类怪的前摇时长（模型用它算 0..1 的蓄力进度）。 */
    public int windupTicks = 20;

    public float manaRatio;
    public float sanityRatio;
    /** sanityMax > 0 才有「理智」这个概念（FERAL 不画条）。 */
    public boolean hasSanity;
    public EnemyVitals.SanityStage sanityStage = EnemyVitals.SanityStage.STABLE;

    public int flags;
    public int targetEntityId;

    /** S26.2 M7 观测长弓手：同步过来的锁定阶段 / 进度 / 目标 id（只读几何表现用）。 */
    public EnemyLock.Stage lockStage = EnemyLock.Stage.IDLE;
    public float lockProgress;
    public int lockTargetId;

    /** 这只怪是不是「透支施法体」（理智条常驻，哪怕 100%）。 */
    public boolean overdraft;
    public boolean enraged;
    public boolean mutated;
    public boolean casting;
    public boolean guarding;
    public float slideSide;

    /** S31 双 Boss 渲染态快照（客户端由 DATA_BOSS_STATE 解包同步）。 */
    public BossBrain.Phase bossPhase = BossBrain.Phase.PHASE_1;
    public BossBrain.Arbiter.Module arbiterModule = BossBrain.Arbiter.Module.HEAVY;
    public boolean prayerMutated;
    public boolean prayerOverdrafting;

    public boolean isCasting() {
        return this.casting || this.pose.isCast();
    }
}

package com.cloudalbum.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 错误码全表（08 §10）。格式：CA-<域>-<3位>。
 */
@Getter
public enum ErrorCode {

    // ===== 通用（COM） =====
    COM_001("CA-COM-001", HttpStatus.BAD_REQUEST, "请求格式错误"),
    COM_002("CA-COM-002", HttpStatus.BAD_REQUEST, "参数校验失败"),
    COM_003("CA-COM-003", HttpStatus.UNAUTHORIZED, "未登录或登录已过期"),
    COM_004("CA-COM-004", HttpStatus.FORBIDDEN, "无权执行此操作"),
    COM_005("CA-COM-005", HttpStatus.NOT_FOUND, "资源不存在"),
    COM_006("CA-COM-006", HttpStatus.CONFLICT, "资源状态冲突"),
    COM_007("CA-COM-007", HttpStatus.PRECONDITION_FAILED, "版本已变更（If-Match 失败）"),
    COM_008("CA-COM-008", HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁"),
    COM_009("CA-COM-009", HttpStatus.SERVICE_UNAVAILABLE, "服务暂不可用"),
    COM_999("CA-COM-999", HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),

    // ===== 账户（ACC） =====
    ACC_001("CA-ACC-001", HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    ACC_002("CA-ACC-002", HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    ACC_003("CA-ACC-003", HttpStatus.UNAUTHORIZED, "令牌无效或已过期"),
    ACC_004("CA-ACC-004", HttpStatus.LOCKED, "账号已锁定，请稍后再试"),
    ACC_005("CA-ACC-005", HttpStatus.FORBIDDEN, "账号已禁用"),
    ACC_006("CA-ACC-006", HttpStatus.CONFLICT, "用户名已存在"),
    ACC_007("CA-ACC-007", HttpStatus.UNPROCESSABLE_ENTITY, "口令强度不足（至少 10 位且含字母与数字）"),
    ACC_008("CA-ACC-008", HttpStatus.CONFLICT, "系统必须保留至少一名管理员"),
    ACC_009("CA-ACC-009", HttpStatus.FORBIDDEN, "不能删除当前登录账号"),
    ACC_010("CA-ACC-010", HttpStatus.UNAUTHORIZED, "刷新令牌已失效，请重新登录"),
    ACC_011("CA-ACC-011", HttpStatus.CONFLICT, "实例已完成初始化，禁止重复执行向导"),
    ACC_012("CA-ACC-012", HttpStatus.CONFLICT, "超出配额（资产数或存储字节）"),

    ACC_013("CA-ACC-013", HttpStatus.UNPROCESSABLE_ENTITY, "配对码无效、已过期或已使用"),
    ACC_014("CA-ACC-014", HttpStatus.UNAUTHORIZED, "设备未授权或已被远程下线"),

    // ===== 存储（STO） =====
    STO_001("CA-STO-001", HttpStatus.NOT_FOUND, "存储后端不存在"),
    STO_002("CA-STO-002", HttpStatus.UNPROCESSABLE_ENTITY, "连接失败"),
    STO_003("CA-STO-003", HttpStatus.UNAUTHORIZED, "认证失败，请检查用户名/密钥"),
    STO_004("CA-STO-004", HttpStatus.CONFLICT, "该后端仍被媒体库挂载，无法删除"),
    STO_005("CA-STO-005", HttpStatus.UNPROCESSABLE_ENTITY, "协议不支持该操作"),
    STO_006("CA-STO-006", HttpStatus.UNPROCESSABLE_ENTITY, "后端为只读，禁止写入"),
    STO_007("CA-STO-007", HttpStatus.NOT_FOUND, "目录不存在或无权限"),
    STO_008("CA-STO-008", HttpStatus.UNPROCESSABLE_ENTITY, "路径非法（越界或包含非法字符）"),
    STO_009("CA-STO-009", HttpStatus.GATEWAY_TIMEOUT, "连接超时"),
    STO_010("CA-STO-010", HttpStatus.UNPROCESSABLE_ENTITY, "配置缺少必填字段"),
    STO_011("CA-STO-011", HttpStatus.UNPROCESSABLE_ENTITY, "目标地址不允许（SSRF 防护）"),

    // ===== 媒体库（LIB） =====
    LIB_001("CA-LIB-001", HttpStatus.NOT_FOUND, "媒体库不存在"),
    LIB_002("CA-LIB-002", HttpStatus.FORBIDDEN, "无权访问该媒体库"),
    LIB_003("CA-LIB-003", HttpStatus.NOT_FOUND, "资产不存在"),
    LIB_004("CA-LIB-004", HttpStatus.CONFLICT, "资产已删除（墓碑）"),
    LIB_005("CA-LIB-005", HttpStatus.CONFLICT, "后端已挂载到该库"),
    LIB_006("CA-LIB-006", HttpStatus.UNPROCESSABLE_ENTITY, "后端不属于该库"),
    LIB_007("CA-LIB-007", HttpStatus.UNPROCESSABLE_ENTITY, "资产已在该相册中"),
    LIB_008("CA-LIB-008", HttpStatus.UNPROCESSABLE_ENTITY, "批量操作条目超限（≤500）"),
    LIB_009("CA-LIB-009", HttpStatus.CONFLICT, "媒体库资产数已达上限"),
    LIB_010("CA-LIB-010", HttpStatus.UNPROCESSABLE_ENTITY, "不能修改该字段"),
    LIB_011("CA-LIB-011", HttpStatus.CONFLICT, "回收站中的资产不能重复删除"),
    LIB_012("CA-LIB-012", HttpStatus.UNPROCESSABLE_ENTITY, "时间格式非法（需 ISO-8601）"),
    LIB_013("CA-LIB-013", HttpStatus.CONFLICT, "打包条目过多或体积超限，请分卷下载"),

    // ===== 上传（IMP） =====
    IMP_001("CA-IMP-001", HttpStatus.PAYLOAD_TOO_LARGE, "文件超过大小上限"),
    IMP_002("CA-IMP-002", HttpStatus.NOT_FOUND, "上传会话不存在或已过期"),
    IMP_003("CA-IMP-003", HttpStatus.CONFLICT, "分片缺失，无法完成合并"),
    IMP_004("CA-IMP-004", HttpStatus.UNPROCESSABLE_ENTITY, "文件校验失败：哈希不一致"),
    IMP_005("CA-IMP-005", HttpStatus.UNPROCESSABLE_ENTITY, "文件类型不支持"),
    IMP_006("CA-IMP-006", HttpStatus.CONFLICT, "上传会话已完成"),
    IMP_007("CA-IMP-007", HttpStatus.FORBIDDEN, "目标后端不可写"),
    IMP_008("CA-IMP-008", HttpStatus.UNPROCESSABLE_ENTITY, "目标路径非法"),
    IMP_009("CA-IMP-009", HttpStatus.CONFLICT, "目标已存在同名文件"),

    // ===== 浏览（VIE） =====
    VIE_001("CA-VIE-001", HttpStatus.NOT_FOUND, "派生件不存在"),
    VIE_002("CA-VIE-002", HttpStatus.ACCEPTED, "缩略图生成中"),
    VIE_003("CA-VIE-003", HttpStatus.SERVICE_UNAVAILABLE, "原件不可用且无预览图"),
    VIE_004("CA-VIE-004", HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE, "请求的字节范围无效"),
    VIE_005("CA-VIE-005", HttpStatus.UNPROCESSABLE_ENTITY, "size 参数非法（可选 s/m/l）"),
    VIE_006("CA-VIE-006", HttpStatus.CONFLICT, "视频格式不受浏览器支持，请下载后播放"),
    VIE_007("CA-VIE-007", HttpStatus.ACCEPTED, "视频转码中"),

    // ===== 检索（SRH） =====
    SRH_001("CA-SRH-001", HttpStatus.BAD_REQUEST, "查询语句过长"),
    SRH_002("CA-SRH-002", HttpStatus.BAD_REQUEST, "时间范围非法"),
    SRH_003("CA-SRH-003", HttpStatus.BAD_REQUEST, "排序参数非法"),
    SRH_004("CA-SRH-004", HttpStatus.BAD_REQUEST, "标签或人物参数非法"),
    SRH_005("CA-SRH-005", HttpStatus.UNPROCESSABLE_ENTITY, "结果过深，请收窄筛选条件"),
    SRH_006("CA-SRH-006", HttpStatus.UNPROCESSABLE_ENTITY, "未指定媒体库或可见库为空"),

    // ===== 组织（ORG） =====
    ORG_001("CA-ORG-001", HttpStatus.NOT_FOUND, "相册不存在"),
    ORG_002("CA-ORG-002", HttpStatus.CONFLICT, "相册名称重复"),
    ORG_003("CA-ORG-003", HttpStatus.UNPROCESSABLE_ENTITY, "封面资产不在该相册中"),
    ORG_004("CA-ORG-004", HttpStatus.CONFLICT, "标签名称重复"),
    ORG_005("CA-ORG-005", HttpStatus.UNPROCESSABLE_ENTITY, "单资产标签数超限"),
    ORG_006("CA-ORG-006", HttpStatus.CONFLICT, "人物名称重复"),
    ORG_007("CA-ORG-007", HttpStatus.FORBIDDEN, "只能删除自己的评论"),
    ORG_008("CA-ORG-008", HttpStatus.UNPROCESSABLE_ENTITY, "智能相册规则非法"),

    // ===== 分享（SHR） =====
    SHR_001("CA-SHR-001", HttpStatus.NOT_FOUND, "分享不存在"),
    SHR_002("CA-SHR-002", HttpStatus.FORBIDDEN, "无权管理该分享"),
    SHR_003("CA-SHR-003", HttpStatus.UNAUTHORIZED, "需要密码访问"),
    SHR_004("CA-SHR-004", HttpStatus.GONE, "分享已吊销"),
    SHR_005("CA-SHR-005", HttpStatus.GONE, "分享已过期"),
    SHR_006("CA-SHR-006", HttpStatus.GONE, "分享访问次数已达上限"),
    SHR_007("CA-SHR-007", HttpStatus.FORBIDDEN, "分享令牌与会话不匹配"),
    SHR_008("CA-SHR-008", HttpStatus.UNPROCESSABLE_ENTITY, "密码长度非法（4–32）"),
    SHR_009("CA-SHR-009", HttpStatus.UNPROCESSABLE_ENTITY, "分享条目超限"),
    SHR_010("CA-SHR-010", HttpStatus.FORBIDDEN, "该分享禁止下载"),
    SHR_011("CA-SHR-011", HttpStatus.TOO_MANY_REQUESTS, "密码错误次数过多"),
    SHR_012("CA-SHR-012", HttpStatus.UNPROCESSABLE_ENTITY, "有效期非法"),
    SHR_013("CA-SHR-013", HttpStatus.FORBIDDEN, "该分享不允许查看原图"),

    // ===== 同步（SYN） =====
    SYN_001("CA-SYN-001", HttpStatus.BAD_REQUEST, "since 参数非法"),
    SYN_002("CA-SYN-002", HttpStatus.BAD_REQUEST, "limit 超限（≤500）"),
    SYN_003("CA-SYN-003", HttpStatus.CONFLICT, "变更流已裁剪，需要全量重同步"),
    SYN_004("CA-SYN-004", HttpStatus.CONFLICT, "资产已被删除，提交失败"),
    SYN_005("CA-SYN-005", HttpStatus.CONFLICT, "版本冲突，请合并后重试"),

    // ===== 系统（SYS） =====
    SYS_001("CA-SYS-001", HttpStatus.NOT_FOUND, "任务不存在"),
    SYS_002("CA-SYS-002", HttpStatus.CONFLICT, "任务状态不允许该操作"),
    SYS_003("CA-SYS-003", HttpStatus.CONFLICT, "任务已在进行中"),
    SYS_004("CA-SYS-004", HttpStatus.UNPROCESSABLE_ENTITY, "配置项不在白名单"),
    SYS_005("CA-SYS-005", HttpStatus.UNPROCESSABLE_ENTITY, "配置值非法"),
    SYS_006("CA-SYS-006", HttpStatus.UNPROCESSABLE_ENTITY, "备份包版本不兼容"),
    SYS_007("CA-SYS-007", HttpStatus.UNPROCESSABLE_ENTITY, "备份包损坏"),
    SYS_008("CA-SYS-008", HttpStatus.INSUFFICIENT_STORAGE, "缓存目录空间不足"),

    // ===== 树形导航（TRE） =====
    TRE_001("CA-TRE-001", HttpStatus.BAD_REQUEST, "树数据源非法"),
    TRE_002("CA-TRE-002", HttpStatus.NOT_FOUND, "父节点不存在或已被删除"),
    TRE_003("CA-TRE-003", HttpStatus.UNPROCESSABLE_ENTITY, "节点不可作为拖放目标"),
    TRE_004("CA-TRE-004", HttpStatus.FORBIDDEN, "该节点不支持移动或重命名"),
    TRE_005("CA-TRE-005", HttpStatus.UNPROCESSABLE_ENTITY, "树深度超过上限"),
    TRE_006("CA-TRE-006", HttpStatus.UNPROCESSABLE_ENTITY, "目标位置已存在同名节点"),
    TRE_007("CA-TRE-007", HttpStatus.CONFLICT, "节点已被其他操作修改"),
    TRE_008("CA-TRE-008", HttpStatus.UNPROCESSABLE_ENTITY, "游标非法或已过期");

    private final String code;
    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(String code, HttpStatus status, String defaultMessage) {
        this.code = code;
        this.status = status;
        this.defaultMessage = defaultMessage;
    }
}
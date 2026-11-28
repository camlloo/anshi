package dev.anshi.family.dto;

/** 登录成功返回监督者令牌（typ=USER）。长辈端走 /auth/elder-code 换短令牌（后续里程碑）。 */
public record LoginResp(String token, Long userId, String username) {
}

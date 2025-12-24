/*
 * Copyright (c) 2022 KCloud-Platform-Alibaba Author or Authors. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */
package com.orion.core.dto;

import com.orion.core.constans.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;


/**
 * 状态码
 * @author siman
 */
@Getter
@AllArgsConstructor
public enum StatusEnum implements BaseEnum {

	OK(200, "请求成功"),

	BAD_REQUEST(400, "错误请求"),

	UNAUTHORIZED(401, "登录状态已过期"),

	FORBIDDEN(403, "访问拒绝，没有权限"),

	NOT_FOUND(404, "无法找到请求的资源"),

	TOO_MANY_REQUESTS(429, "请求太频繁"),

	INTERNAL_SERVER_ERROR(500, "服务器内部错误，无法完成请求"),

	BAD_GATEWAY(502, "错误网关"),

	SERVICE_UNAVAILABLE(503, "服务正在维护"),

	CUSTOM_SERVER_ERROR(512, "自定义服务器错误");

	private final Integer code;

	private final String msg;

	public static StatusEnum fromCode(int code) {
		return BaseEnum.fromCode(StatusEnum.class, code);
	}
}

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

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

import static com.orion.core.dto.StatusEnum.CUSTOM_SERVER_ERROR;
import static com.orion.core.dto.StatusEnum.OK;


/**
 * 响应结果
 * @author wangsiming
 */
@Data
public class Result<T> implements Serializable {

	@Serial
	private static final long serialVersionUID = -1286769110881865369L;

	private int code;

	private String msg;

	private T data;

	public boolean success() {
		return this.code == OK.getCode();
	}

	public boolean error() {
		return !success();
	}

	public static <T> Result<T> of(T data) {
		Result<T> result = new Result<>();
		result.setData(data);
		result.setCode(OK.getCode());
		result.setMsg(OK.getMsg());
		return result;
	}

	public static <T> Result<T> ok() {
		Result<T> result = new Result<>();
		result.setCode(OK.getCode());
		result.setMsg(OK.getMsg());
		return result;
	}
	public static <T> Result<T> fail(int code) {
		Result<T> result = new Result<>();
		result.setCode(code);
		result.setMsg(StatusEnum.fromCode(code).getMsg());
		return result;
	}

	public static <T> Result<T> fail(int code, String msg) {
		Result<T> result = new Result<>();
		result.setCode(code);
		result.setMsg(msg);
		return result;
	}

	public static <T> Result<T> fail(String msg) {
		Result<T> result = new Result<>();
		result.setCode(CUSTOM_SERVER_ERROR.getCode());
		result.setMsg(msg);
		return result;
	}

	public static <T> Result<T> fail(StatusEnum statusEnum) {
		Result<T> result = new Result<>();
		result.setCode(statusEnum.getCode());
		result.setMsg(statusEnum.getMsg());
		return result;
	}

}

package com.project.assistant.ocr;

/** 이미지에서 글자를 읽는 외부 서비스. */
public interface OcrGateway {

	/**
	 * @param format "png" 또는 "jpg"
	 * @return 줄바꿈으로 나눈 글자. 읽힌 글자가 없으면 빈 문자열
	 */
	String read(byte[] image, String format) throws OcrException;

}

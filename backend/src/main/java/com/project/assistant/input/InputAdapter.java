package com.project.assistant.input;

import com.project.assistant.document.FileType;

/**
 * 입력 경로 하나. 원본 한 건을 읽어 문서 내용으로 바꾼다.
 * 업로드({@link UploadAdapter})가 구현하고, 이후 Gmail 어댑터도 같은 인터페이스로 추가한다.
 */
public interface InputAdapter {

	/** 문서의 source 값 (upload, gmail, kakao_txt) */
	String source(FileType fileType);

	/** 원본을 읽는다. 형식을 읽지 못하면 {@link InputReadException}. */
	ParsedInput read(InputFile file) throws InputReadException;

	/** 읽을 원본 */
	record InputFile(String filename, FileType type, byte[] content) {
	}

	/** 읽은 결과. 알 수 없는 값은 null. */
	record ParsedInput(String title, String sender, java.time.OffsetDateTime receivedAt, String rawText) {
	}

}

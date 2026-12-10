package com.project.assistant.document;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 올린 원본 파일을 로컬 폴더에 그대로 저장한다. DB에는 이 폴더 안의 파일 이름만 둔다. */
@Component
public class OriginalFileStore {

	private final Path root;

	public OriginalFileStore(@Value("${app.upload-dir}") String uploadDir) {
		this.root = Path.of(uploadDir).toAbsolutePath().normalize();
	}

	/** 저장하고 폴더 안의 상대 경로(파일 이름)를 돌려준다. 사용자가 올린 이름은 경로에 쓰지 않는다. */
	public String save(byte[] content, FileType type) {
		String name = UUID.randomUUID() + "." + extension(type);
		try {
			Files.createDirectories(root);
			Files.write(root.resolve(name), content);
			return name;
		}
		catch (IOException ex) {
			throw new UncheckedIOException("원본 파일을 저장하지 못했습니다.", ex);
		}
	}

	public byte[] read(String storedPath) throws IOException {
		Path file = root.resolve(storedPath).normalize();
		if (!file.startsWith(root)) {
			throw new IOException("저장 폴더 밖의 경로입니다.");
		}
		return Files.readAllBytes(file);
	}

	private static String extension(FileType type) {
		return switch (type) {
			case EML -> "eml";
			case KAKAO_TXT -> "txt";
			case IMAGE -> "img";
			case PDF -> "pdf";
			case CSV -> "csv";
			case SLACK_MSG, CHAT_MSG -> "txt";
		};
	}

}

package jp.co.highjunk.equipment.common.validation;

import java.util.Locale;

import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jp.co.highjunk.equipment.common.config.AppProperties;
import jp.co.highjunk.equipment.common.error.ErrorMessages;
import lombok.RequiredArgsConstructor;

/**
 * {@link CsvFile} の中身。
 * 形式のチェックの誤りは、コードが文に直されずに返るため、ここで文にしてから誤りにする。
 */
@RequiredArgsConstructor
public class CsvFileCheck implements ConstraintValidator<CsvFile, MultipartFile> {

	private final AppProperties appProperties;

	private final ErrorMessages errorMessages;

	@Override
	public boolean isValid(MultipartFile file, ConstraintValidatorContext context) {
		String code = codeFor(file);
		if (code == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(errorMessages.get(code)).addConstraintViolation();
		return false;
	}

	/** 守れていなければ、最初に当てはまった1つのコード。守れていれば null。 */
	private String codeFor(MultipartFile file) {
		if (file == null || file.getOriginalFilename() == null || file.getOriginalFilename().isEmpty()) {
			return "E00045";
		}
		if (!file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(".csv")) {
			return "E00046";
		}
		if (file.getSize() > appProperties.csvMaxSize().toBytes()) {
			return "E00047";
		}
		return null;
	}
}

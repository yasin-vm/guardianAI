from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """Application settings, loaded from environment variables / backend/.env."""

    model_config = SettingsConfigDict(
        env_file=".env", env_file_encoding="utf-8", extra="ignore"
    )

    environment: str = "development"
    database_url: str = (
        "postgresql+psycopg://guardian:guardian_dev_password@localhost:5432/guardian"
    )
    cors_origins: str = "http://localhost:5173,http://localhost:3000"
    secret_key: str = "change-me"
    access_token_expire_minutes: int = 30
    refresh_token_expire_days: int = 7
    login_rate_limit: str = "5/minute"
    pair_rate_limit: str = "10/minute"
    pairing_code_expire_minutes: int = 10
    pairing_lockout_max_attempts: int = 5
    pairing_lockout_minutes: int = 15
    gemini_api_key: str = ""
    gemini_model: str = ""  # set in .env; never hard-code model names
    firebase_credentials_path: str = ""
    firebase_project_id: str = ""

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()


settings = get_settings()

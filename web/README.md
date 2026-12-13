# GuardianAI Web Portal

Role-based React + TypeScript portal for parents, with an aggregate-only Admin
Portal planned for Milestone 10.

```bash
npm install
copy .env.example .env
npm run dev
```

Set `VITE_API_BASE_URL` in `.env` to the FastAPI backend URL. It defaults to
`http://localhost:8000`.

Build and type-check with:

```bash
npm run build
npx tsc --noEmit
```

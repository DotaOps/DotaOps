import { AuthLayout } from "@/components/auth/auth-layout";
import { LoginForm } from "@/components/auth/login-form";

export default async function LoginPage({
  searchParams
}: {
  searchParams: Promise<{ emailConfirmation?: string; steamLogin?: string; steamLogout?: string }>;
}) {
  const { emailConfirmation, steamLogin, steamLogout } = await searchParams;
  return (
    <AuthLayout mode="login">
      <LoginForm emailConfirmation={emailConfirmation} steamLogin={steamLogin} steamLogout={steamLogout} />
    </AuthLayout>
  );
}

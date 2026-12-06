#include "RacingHUD.h"
#include "RacingCar.h"
#include "RacingGameMode.h"
#include "Engine/Canvas.h"
#include "Engine/Engine.h"
#include "Engine/Font.h"
#include "Engine/World.h"
#include "GameFramework/PlayerController.h"

ARacingHUD::ARacingHUD()
{
	bShowTouch = (PLATFORM_ANDROID || PLATFORM_IOS);
}

void ARacingHUD::DrawHUD()
{
	Super::DrawHUD();
	if (!Canvas) { return; }

	U = Canvas->ClipY / 1080.f;
	Font = GEngine ? GEngine->GetLargeFont() : nullptr;

	const ARacingGameMode* GM = GetWorld()->GetAuthGameMode<ARacingGameMode>();
	const APlayerController* PC = GetOwningPlayerController();
	const ARacingCar* Car = PC ? Cast<ARacingCar>(PC->GetPawn()) : nullptr;

	LayoutButtons(GM);
	UpdateTouches();

	if (Car) { DrawDashboard(Car); }
	if (GM) { DrawRaceInfo(GM, Car); }
	if (bShowTouch) { DrawTouchButtons(); }
}

void ARacingHUD::LayoutButtons(const ARacingGameMode* GM)
{
	const float W = Canvas->ClipX;
	const float H = Canvas->ClipY;
	auto Set = [this](ETouchButton::Type B, const TCHAR* Label, float X, float Y, float BW, float BH)
	{
		FTouchButton& Btn = Buttons[B];
		Btn.Label = Label;
		Btn.X = X; Btn.Y = Y; Btn.W = BW; Btn.H = BH;
	};
	Set(ETouchButton::SteerLeft, TEXT("<"), 50 * U, H - 330 * U, 250 * U, 280 * U);
	Set(ETouchButton::SteerRight, TEXT(">"), 330 * U, H - 330 * U, 250 * U, 280 * U);
	Set(ETouchButton::Throttle, TEXT("GAS"), W - 290 * U, H - 430 * U, 240 * U, 380 * U);
	Set(ETouchButton::Brake, TEXT("BRAKE"), W - 560 * U, H - 300 * U, 240 * U, 250 * U);
	Set(ETouchButton::Handbrake, TEXT("E-BRAKE"), W - 560 * U, H - 470 * U, 240 * U, 140 * U);
	Set(ETouchButton::Camera, TEXT("CAM"), W - 200 * U, 30 * U, 170 * U, 100 * U);
	Set(ETouchButton::Reset, TEXT("RESET"), W - 400 * U, 30 * U, 170 * U, 100 * U);
	Set(ETouchButton::Restart, TEXT("RESTART"), W * 0.5f - 200 * U, H * 0.5f + 170 * U, 400 * U, 130 * U);
	Buttons[ETouchButton::Restart].bVisible = GM && GM->GetRaceState() == ERaceState::Finished;
}

void ARacingHUD::UpdateTouches()
{
	bool bNewDown[ETouchButton::Count] = {};
	if (const APlayerController* PC = GetOwningPlayerController())
	{
		for (int32 Finger = 0; Finger < 10; ++Finger)
		{
			float X = 0.f, Y = 0.f;
			bool bPressed = false;
			PC->GetInputTouchState(static_cast<ETouchIndex::Type>(Finger), X, Y, bPressed);
			if (!bPressed) { continue; }
			bShowTouch = true; // a touch screen was used: show controls from now on
			for (int32 b = 0; b < ETouchButton::Count; ++b)
			{
				const FTouchButton& Btn = Buttons[b];
				const float PadX = Btn.W * 0.1f, PadY = Btn.H * 0.1f; // forgiving hit area
				if (Btn.bVisible && X >= Btn.X - PadX && X <= Btn.X + Btn.W + PadX && Y >= Btn.Y - PadY && Y <= Btn.Y + Btn.H + PadY)
				{
					bNewDown[b] = true;
				}
			}
		}
	}
	for (int32 b = 0; b < ETouchButton::Count; ++b)
	{
		Buttons[b].bPressed = bNewDown[b] && !Buttons[b].bDown;
		Buttons[b].bDown = bNewDown[b];
	}
}

void ARacingHUD::DrawTouchButtons()
{
	for (int32 b = 0; b < ETouchButton::Count; ++b)
	{
		const FTouchButton& Btn = Buttons[b];
		if (!Btn.bVisible) { continue; }
		const FLinearColor Fill = Btn.bDown ? FLinearColor(1.f, 1.f, 1.f, 0.45f) : FLinearColor(0.f, 0.f, 0.f, 0.35f);
		DrawRect(Fill, Btn.X, Btn.Y, Btn.W, Btn.H);
		// outline
		const float T = 3.f * U;
		const FLinearColor Edge(1.f, 1.f, 1.f, 0.6f);
		DrawRect(Edge, Btn.X, Btn.Y, Btn.W, T);
		DrawRect(Edge, Btn.X, Btn.Y + Btn.H - T, Btn.W, T);
		DrawRect(Edge, Btn.X, Btn.Y, T, Btn.H);
		DrawRect(Edge, Btn.X + Btn.W - T, Btn.Y, T, Btn.H);
		DrawCentered(Btn.Label, Btn.X + Btn.W * 0.5f, Btn.Y + Btn.H * 0.5f - 22 * U, 1.3f * U, FLinearColor::White);
	}
}

void ARacingHUD::DrawDashboard(const ARacingCar* Car)
{
	const float CX = Canvas->ClipX * 0.5f;
	const float Bottom = Canvas->ClipY;

	// RPM bar
	const float BarW = 460 * U, BarH = 22 * U;
	const float BarX = CX - BarW * 0.5f, BarY = Bottom - 70 * U;
	const float Frac = FMath::Clamp(Car->GetEngineRpm() / Car->GetRedlineRpm(), 0.f, 1.f);
	DrawRect(FLinearColor(0, 0, 0, 0.5f), BarX - 4 * U, BarY - 4 * U, BarW + 8 * U, BarH + 8 * U);
	const FLinearColor RpmColor = Frac > 0.9f ? FLinearColor(1.f, 0.1f, 0.1f) : (Frac > 0.75f ? FLinearColor(1.f, 0.7f, 0.1f) : FLinearColor(0.2f, 0.9f, 0.3f));
	DrawRect(RpmColor, BarX, BarY, BarW * Frac, BarH);

	const FString Speed = FString::Printf(TEXT("%d"), FMath::RoundToInt(Car->GetSpeedKmh()));
	DrawCentered(Speed, CX, Bottom - 230 * U, 3.2f * U, FLinearColor::White);
	DrawCentered(TEXT("km/h"), CX, Bottom - 125 * U, 1.0f * U, FLinearColor(0.8f, 0.8f, 0.8f));

	const int32 Gear = Car->GetGear();
	const FString GearText = Gear < 0 ? TEXT("R") : (Gear == 0 ? TEXT("N") : FString::FromInt(Gear));
	DrawCentered(GearText, CX + 300 * U, Bottom - 175 * U, 2.0f * U, FLinearColor(1.f, 0.8f, 0.2f));

	FString Aids;
	if (Car->IsAbsActive()) { Aids += TEXT("ABS  "); }
	if (Car->IsTcsActive()) { Aids += TEXT("TCS"); }
	if (!Car->IsTcsEnabled()) { Aids = TEXT("TCS OFF"); }
	if (!Aids.IsEmpty()) { DrawCentered(Aids, CX - 300 * U, Bottom - 165 * U, 1.0f * U, FLinearColor(1.f, 0.6f, 0.1f)); }
}

void ARacingHUD::DrawRaceInfo(const ARacingGameMode* GM, const ARacingCar* Car)
{
	const float X = 40 * U;
	float Y = 30 * U;
	const float Line = 48 * U;
	const FLinearColor White = FLinearColor::White;
	const ERaceState State = GM->GetRaceState();

	if (Car)
	{
		DrawText(FString::Printf(TEXT("POS  %d / %d"), Car->RacePosition, GM->GetCars().Num()), White, X, Y, Font, 1.3f * U); Y += Line * 1.2f;
		const int32 Lap = FMath::Clamp(Car->LapsDone + 1, 1, GM->TotalLaps);
		DrawText(FString::Printf(TEXT("LAP  %d / %d"), Lap, GM->TotalLaps), White, X, Y, Font, 1.1f * U); Y += Line;
		const float RaceTime = Car->bFinished ? Car->FinishTime : GM->GetRaceTime();
		DrawText(TEXT("TIME ") + FormatTime(RaceTime), White, X, Y, Font, 1.0f * U); Y += Line;
		DrawText(TEXT("LAST ") + FormatTime(Car->LastLapTime), White, X, Y, Font, 1.0f * U); Y += Line;
		DrawText(TEXT("BEST ") + FormatTime(Car->BestLapTime), FLinearColor(0.6f, 0.4f, 1.f), X, Y, Font, 1.0f * U);
	}

	// Standings (top right, under the CAM/RESET buttons)
	TArray<const ARacingCar*> Sorted;
	for (const ARacingCar* C : GM->GetCars()) { if (C) { Sorted.Add(C); } }
	Sorted.Sort([](const ARacingCar& A, const ARacingCar& B) { return A.RacePosition < B.RacePosition; });
	float SY = 150 * U;
	const float SX = Canvas->ClipX - 380 * U;
	DrawRect(FLinearColor(0, 0, 0, 0.35f), SX - 10 * U, SY - 8 * U, 360 * U, (Sorted.Num() * 38 + 14) * U);
	for (const ARacingCar* C : Sorted)
	{
		const FLinearColor Col = (C == Car) ? FLinearColor(1.f, 0.85f, 0.2f) : White;
		DrawText(FString::Printf(TEXT("%d. %s"), C->RacePosition, *C->DriverName), Col, SX, SY, Font, 0.8f * U);
		SY += 38 * U;
	}

	const float CX = Canvas->ClipX * 0.5f;
	const float CY = Canvas->ClipY * 0.5f;
	if (State == ERaceState::Countdown)
	{
		const int32 N = FMath::Clamp(3 - FMath::FloorToInt(GM->GetStateTime()), 1, 3);
		DrawCentered(FString::FromInt(N), CX, CY - 200 * U, 5.f * U, FLinearColor(1.f, 0.2f, 0.1f));
	}
	else if (State == ERaceState::Racing && GM->GetStateTime() < 1.2f)
	{
		DrawCentered(TEXT("GO!"), CX, CY - 200 * U, 5.f * U, FLinearColor(0.2f, 1.f, 0.3f));
	}
	else if (State == ERaceState::Finished && Car)
	{
		DrawRect(FLinearColor(0, 0, 0, 0.55f), CX - 420 * U, CY - 250 * U, 840 * U, 400 * U);
		DrawCentered(FString::Printf(TEXT("FINISHED  P%d"), Car->FinishOrder), CX, CY - 220 * U, 2.4f * U, FLinearColor(1.f, 0.85f, 0.2f));
		DrawCentered(TEXT("Total  ") + FormatTime(Car->FinishTime), CX, CY - 90 * U, 1.3f * U, White);
		DrawCentered(TEXT("Best lap  ") + FormatTime(Car->BestLapTime), CX, CY - 30 * U, 1.3f * U, White);
		if (!bShowTouch) { DrawCentered(TEXT("Press ENTER to race again"), CX, CY + 60 * U, 1.0f * U, FLinearColor(0.8f, 0.8f, 0.8f)); }
	}

	if (!bShowTouch && State != ERaceState::Finished && GM->GetRaceTime() < 12.f)
	{
		DrawText(TEXT("W/Up: Gas   S/Down: Brake/Reverse   A,D / Left,Right: Steer   Space: Handbrake   C: Camera   R: Reset   T: Traction control"),
			FLinearColor(1, 1, 1, 0.8f), 40 * U, Canvas->ClipY - 50 * U, Font, 0.6f * U);
	}
}

void ARacingHUD::DrawCentered(const FString& Text, float CenterX, float Y, float Scale, const FLinearColor& Color)
{
	float W = 0.f, H = 0.f;
	GetTextSize(Text, W, H, Font, Scale);
	DrawText(Text, Color, CenterX - W * 0.5f, Y, Font, Scale);
}

FString ARacingHUD::FormatTime(float Seconds)
{
	if (Seconds <= 0.f) { return TEXT("-:--.---"); }
	const int32 Minutes = FMath::FloorToInt(Seconds / 60.f);
	const float Rest = Seconds - Minutes * 60.f;
	return FString::Printf(TEXT("%d:%06.3f"), Minutes, Rest);
}

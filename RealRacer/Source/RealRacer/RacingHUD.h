#pragma once

#include "CoreMinimal.h"
#include "GameFramework/HUD.h"
#include "RacingHUD.generated.h"

class ARacingCar;
class ARacingGameMode;
class UFont;

namespace ETouchButton
{
	enum Type : uint8
	{
		SteerLeft,
		SteerRight,
		Throttle,
		Brake,
		Handbrake,
		Camera,
		Reset,
		Restart,
		Count
	};
}

/** Draws speedometer / race info and handles multi-touch buttons on phones. */
UCLASS()
class REALRACER_API ARacingHUD : public AHUD
{
	GENERATED_BODY()

public:
	ARacingHUD();

	virtual void DrawHUD() override;

	bool IsButtonDown(ETouchButton::Type Button) const { return bShowTouch && Buttons[Button].bVisible && Buttons[Button].bDown; }
	bool WasButtonPressed(ETouchButton::Type Button) const { return bShowTouch && Buttons[Button].bVisible && Buttons[Button].bPressed; }

private:
	struct FTouchButton
	{
		FString Label;
		float X = 0.f, Y = 0.f, W = 0.f, H = 0.f;
		bool bVisible = true;
		bool bDown = false;
		bool bPressed = false;
	};

	void LayoutButtons(const ARacingGameMode* GM);
	void UpdateTouches();
	void DrawTouchButtons();
	void DrawDashboard(const ARacingCar* Car);
	void DrawRaceInfo(const ARacingGameMode* GM, const ARacingCar* Car);
	void DrawCentered(const FString& Text, float CenterX, float Y, float Scale, const FLinearColor& Color);
	static FString FormatTime(float Seconds);

	FTouchButton Buttons[ETouchButton::Count];
	bool bShowTouch = false;
	float U = 1.f; // UI scale relative to 1080p
	UFont* Font = nullptr;
};

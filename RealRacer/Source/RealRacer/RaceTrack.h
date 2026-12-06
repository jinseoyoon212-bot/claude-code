#pragma once

#include "CoreMinimal.h"
#include "GameFramework/Actor.h"
#include "RaceTrack.generated.h"

class USplineComponent;
class UProceduralMeshComponent;
class UInstancedStaticMeshComponent;
class UStaticMesh;
class UMaterialInterface;
class UMaterialInstanceDynamic;

/** A ~3 km closed circuit generated entirely at runtime: asphalt, curbs, run-off, walls, trees, grandstands. */
UCLASS()
class REALRACER_API ARaceTrack : public AActor
{
	GENERATED_BODY()

public:
	ARaceTrack();

	void BuildTrack();

	// All distances in centimetres along the racing line.
	float GetLength() const;
	float WrapDistance(float Distance) const;
	FVector GetLocationAtDistance(float Distance) const;
	FVector GetDirectionAtDistance(float Distance) const;
	FVector GetRightAtDistance(float Distance) const;
	float GetDistanceAtLocation(const FVector& WorldLocation) const;
	FTransform GetGridTransform(int32 Slot) const;

	/** Road width in metres. */
	UPROPERTY(EditAnywhere, Category = "Track")
	float RoadWidth = 14.f;

	/** Distance from road edge to the barrier, cm. */
	UPROPERTY(EditAnywhere, Category = "Track")
	float WallOffset = 1000.f;

	UPROPERTY(EditAnywhere, Category = "Track")
	float WallHeight = 120.f;

protected:
	virtual void BeginPlay() override;

private:
	UMaterialInstanceDynamic* MakeMaterial(const FLinearColor& Color);
	void BuildScenery(const FBox& Bounds);

	UPROPERTY(VisibleAnywhere) TObjectPtr<USceneComponent> Root;
	UPROPERTY(VisibleAnywhere) TObjectPtr<USplineComponent> Spline;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UProceduralMeshComponent> RoadMesh;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UProceduralMeshComponent> CurbMesh;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UProceduralMeshComponent> RunoffMesh;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UProceduralMeshComponent> WallMesh;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UProceduralMeshComponent> GroundMesh;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UInstancedStaticMeshComponent> TreeTrunks;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UInstancedStaticMeshComponent> TreeLeaves;
	UPROPERTY(VisibleAnywhere) TObjectPtr<UInstancedStaticMeshComponent> Props;

	UPROPERTY() TObjectPtr<UMaterialInterface> BaseMaterial;

	bool bBuilt = false;
};
